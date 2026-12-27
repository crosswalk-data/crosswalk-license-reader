/*! ******************************************************************************
 *
 * Pentaho Data Integration
 *
 * Copyright (C) 2026 by Hitachi Vantara : http://www.pentaho.com
 *
 *******************************************************************************
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 ******************************************************************************/

package com.crosswalkdata.license;

import java.security.PublicKey;
import java.time.Instant;
import java.util.UUID;

/**
 * TEST ONLY. Reads one golden file the way PDI does and describes the outcome in one line: status, message and what
 * the license says (term, trial, process limit, machine). The golden tests compare these lines with the stored
 * expectations; the compatibility matrix runs this same class against each published license jar.
 * <p>
 * Methods that not every released license jar has (trials, grace, process limits) are called by name, so it runs
 * against old jars as well.
 */
final class GoldenObservation {

  private GoldenObservation() {
  }

  /**
   * @param check   {@code verify} (what PDI does at startup), {@code entitlement} (what activation and the issuer do
   *                with a license key), {@code decode} (requests and release codes, which carry no signature) or
   *                {@code grants} (v4: what a plugin asking for each grant of a valid activation is told)
   * @param clock   {@code T}, or {@code T+<n>d} / {@code T-<n>d}
   * @param machine {@code golden} or {@code other}
   */
  static String observe( String file, String check, String clock, String machine, PublicKey key ) {
    try {
      String text = GoldenLicenses.text( file );
      long now = clock( clock );
      MachineInfo info = "other".equals( machine ) ? GoldenLicenses.otherMachine() : GoldenLicenses.goldenMachine();
      LicenseVerifier verifier = new LicenseVerifier( key, id -> MachineFingerprint.of( id, info ), () -> now );
      switch ( check ) {
        case "verify":
          return result( verifier.verify( text ), info );
        case "entitlement":
          return result( verifier.verifyEntitlement( text ), info );
        case "decode":
          return decode( text, info );
        case "grants":
          return grants( verifier.verify( text ), info, now );
        default:
          throw new IllegalArgumentException( "unknown check " + check );
      }
    } catch ( LinkageError e ) {
      return "NOT IN THIS VERSION | " + e;
    } catch ( Exception e ) {
      return "ERROR | " + e;
    }
  }

  static long clock( String label ) {
    if ( label.equals( "T" ) ) {
      return GoldenLicenses.T;
    }
    if ( !label.matches( "T[+-]\\d+d" ) ) {
      throw new IllegalArgumentException( "clock is T, T+<n>d or T-<n>d, not " + label );
    }
    long days = Long.parseLong( label.substring( 2, label.length() - 1 ) );
    return GoldenLicenses.T + ( label.charAt( 1 ) == '+' ? days : -days ) * GoldenLicenses.DAY;
  }

  private static String result( LicenseValidationResult r, MachineInfo machine ) {
    StringBuilder line = new StringBuilder( r.getStatus().name() );
    if ( Boolean.TRUE.equals( call( r, "isInGracePeriod" ) ) ) {
      line.append( " grace-until=" ).append( Instant.ofEpochMilli( (Long) call( r, "getGraceEndsAt" ) ) );
    }
    line.append( " | " ).append( r.getMessage() );
    if ( r.getPayload() != null ) {
      line.append( " | " ).append( payload( r.getPayload() ) );
    }
    if ( r.getActivation() != null ) {
      line.append( " " ).append( binding( r.getActivation(), machine ) );
    }
    return line.toString();
  }

  static String payload( LicensePayload p ) {
    return "id=" + p.getLicenseId() + " customer=" + p.getCustomerId() + " edition=" + p.getEdition()
      + " issued=" + Instant.ofEpochMilli( p.getIssuedAt() )
      + " expires=" + ( p.getExpiresAt() == 0 ? "0" : Instant.ofEpochMilli( p.getExpiresAt() ).toString() )
      + ( Boolean.TRUE.equals( call( p, "isTrial" ) ) ? " trial" : "" )
      + " limit=" + limit( call( p, "getInstanceLimit" ) )
      + ( Boolean.TRUE.equals( call( p, "hasEntitlements" ) ) ? v4( p ) : "" );
  }

  /** What only v4 carries: organization, revision, signing key and grants (called by name: older jars lack them). */
  private static String v4( LicensePayload p ) {
    StringBuilder line = new StringBuilder( " org=" ).append( call( p, "getOrganizationId" ) )
      .append( " revision=" ).append( call( p, "getRevision" ) ).append( " key=" ).append( keyName( call( p,
        "getKeyId" ) ) ).append( " grants=" );
    String separator = "";
    for ( Object grant : (java.util.List<?>) call( p, "getEntitlements" ) ) {
      line.append( separator ).append( call( grant, "getId" ) ).append( '[' ).append( day( (Long) call( grant,
        "getEffectiveAt" ) ) ).append( ".." ).append( day( (Long) call( grant, "getExpiresAt" ) ) );
      Object count = call( grant, "getCount" );
      if ( count != null && (Integer) count > 0 ) {
        line.append( ", " ).append( count ).append( ' ' ).append( call( grant, "getUnit" ) );
      }
      line.append( ']' );
      separator = ",";
    }
    return line.toString();
  }

  /** {@code test} for the golden test key, else the id itself. */
  private static String keyName( Object keyId ) {
    try {
      Object test = Class.forName( "com.crosswalkdata.license.TrustedKeys" ).getMethod( "idOf", java.security.PublicKey.class )
        .invoke( null, GoldenLicenses.testPublicKey() );
      return test.equals( keyId ) ? "test" : String.valueOf( keyId );
    } catch ( Exception e ) {
      return String.valueOf( keyId );
    }
  }

  private static String day( long millis ) {
    return millis == 0 ? "" : Instant.ofEpochMilli( millis ).toString().substring( 0, 10 );
  }

  /** For a valid v4 activation: the decision for each of its grants, as a plugin asking for it would get it. */
  private static String grants( LicenseValidationResult r, MachineInfo machine, long now ) throws Exception {
    if ( !r.isValid() || !Boolean.TRUE.equals( call( r.getPayload(), "hasEntitlements" ) ) ) {
      return result( r, machine );
    }
    java.lang.reflect.Method evaluate = Class.forName( "com.crosswalkdata.license.EntitlementDecision" ).getDeclaredMethod(
      "evaluate", LicenseValidationResult.class, Class.forName( "com.crosswalkdata.license.EntitlementId" ), long.class );
    evaluate.setAccessible( true );
    StringBuilder line = new StringBuilder( "GRANTS" );
    for ( Object grant : (java.util.List<?>) call( r.getPayload(), "getEntitlements" ) ) {
      Object decision = evaluate.invoke( null, r, call( grant, "getId" ), now );
      long deadline = (Long) call( decision, "getEffectiveDeadline" );
      line.append( " | " ).append( call( grant, "getId" ) ).append( '=' ).append( call( decision, "getReason" ) )
        .append( deadline == 0 ? "" : " until " + day( deadline ) );
    }
    return line.toString();
  }

  /** Process limits came with format v2: older jars have none to report. */
  private static String limit( Object value ) {
    if ( value == null ) {
      return "n/a";
    }
    InstanceLimit limit = (InstanceLimit) value;
    return limit.isLimited()
      ? limit.getMax() + "/" + limit.getCounting() + "/" + ( limit.isSoft() ? "soft" : "hard" ) : "none";
  }

  private static String binding( Activation a, MachineInfo machine ) {
    if ( !a.isBound() ) {
      return "activation=" + a.getActivationId() + " unbound";
    }
    UUID licenseId = a.getLicense().getLicenseId();
    String whose = a.getFingerprint().equals( MachineFingerprint.of( licenseId, GoldenLicenses.goldenMachine() ) )
      ? "golden-machine" : "unknown-machine";
    return "activation=" + a.getActivationId() + " activated=" + Instant.ofEpochMilli( a.getActivatedAt() )
      + " bound=" + whose;
  }

  private static String decode( String text, MachineInfo machine ) throws LicenseException {
    if ( text.startsWith( ActivationRequest.PREFIX ) ) {
      ActivationRequest r = ActivationRequest.decode( text );
      UUID licenseId = r.getEntitlement().getPayload().getLicenseId();
      return "REQUEST | " + payload( r.getEntitlement().getPayload() ) + " requested="
        + Instant.ofEpochMilli( r.getRequestedAt() ) + " fingerprint="
        + ( r.getFingerprint().equals( MachineFingerprint.of( licenseId, GoldenLicenses.goldenMachine() ) )
        ? "golden-machine" : "unknown-machine" );
    }
    ReleaseCode r = ReleaseCode.decode( text );
    return "RELEASE | license=" + r.getLicenseId() + " activation=" + r.getActivationId() + " released="
      + Instant.ofEpochMilli( r.getReleasedAt() );
  }

  /**
   * Calls a method that only some versions have (trials, grace, process limits), so this class also runs against
   * jars without it: null when this version doesn't have it.
   */
  private static Object call( Object target, String method ) {
    try {
      return target.getClass().getMethod( method ).invoke( target );
    } catch ( NoSuchMethodException e ) {
      return null;
    } catch ( ReflectiveOperationException e ) {
      throw new IllegalStateException( e );
    }
  }
}
