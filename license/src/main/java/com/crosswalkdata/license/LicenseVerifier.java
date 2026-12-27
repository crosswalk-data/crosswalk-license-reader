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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Verifies licenses entirely offline: signature against a trusted public key, expiry, and for an
 * {@link Activation}, that this machine is the activated one. No network access, no server lookup.
 * <p>
 * The library ships no key. {@link #LicenseVerifier()} trusts the key named by configuration: the file in the system
 * property {@value #PUBLIC_KEY_FILE_PROPERTY} or the environment variable {@value #PUBLIC_KEY_FILE_ENV} (X.509 DER or
 * PEM), else the classpath resource {@value #PUBLIC_KEY_RESOURCE}, which a release adds once the signing key exists.
 * Without either it trusts no key, and every license reads as signed by an untrusted key.
 */
public final class LicenseVerifier {

  /** The file holding the public key licenses are checked with (system property). */
  public static final String PUBLIC_KEY_FILE_PROPERTY = "crosswalk.license.publicKeyFile";
  /** The same, as an environment variable; the system property wins. */
  public static final String PUBLIC_KEY_FILE_ENV = "CROSSWALK_LICENSE_PUBLIC_KEY_FILE";
  /** The public key a release puts on the classpath (none does yet). */
  static final String PUBLIC_KEY_RESOURCE = "/com/crosswalkdata/license/license-public-key.der";
  private static final String KEY_ALGORITHM = "EC";

  /**
   * How long an activation keeps PDI running after its license expires, with a warning: time to install a renewal
   * without stopping scheduled work. Only for activations: an expired license key can't be activated.
   */
  public static final int GRACE_PERIOD_DAYS = 14;
  static final long GRACE_PERIOD_MILLIS = GRACE_PERIOD_DAYS * 24L * 60 * 60 * 1000;

  /**
   * How far a v4 license's issue time may lie ahead of this machine's clock (the issuer's clock and this one differ a
   * little): 10 minutes. Within it, the license and its grants starting at the issue time count as started.
   */
  public static final long ISSUE_CLOCK_TOLERANCE_MILLIS = 10L * 60 * 1000;

  /** Checks v1 to v3 licenses, which name no key: exactly as before trusted key lists existed. */
  private final PublicKey publicKey;
  /** Checks v4 licenses, by the key id they name. */
  private final TrustedKeys trustedKeys;
  private final Function<UUID, MachineFingerprint> thisMachine;
  private final LongSupplier clock;

  public LicenseVerifier() throws LicenseException {
    this( configuredPublicKey(), builtInTrustedKeys() );
  }

  /** Verify against another public key (tests, or an issuer checking keys it signed with a different key). */
  public LicenseVerifier( PublicKey publicKey ) {
    this( publicKey, MachineFingerprint::ofThisMachine, System::currentTimeMillis );
  }

  /**
   * Verify v1 to v3 licenses against {@code legacyKey} and v4 licenses against the key they name in {@code trusted}.
   */
  public LicenseVerifier( PublicKey legacyKey, TrustedKeys trusted ) {
    this( legacyKey, trusted, MachineFingerprint::ofThisMachine, System::currentTimeMillis );
  }

  /** For tests: a given machine and clock. */
  LicenseVerifier( PublicKey publicKey, Function<UUID, MachineFingerprint> thisMachine, LongSupplier clock ) {
    this( publicKey, TrustedKeys.of( publicKey ), thisMachine, clock );
  }

  LicenseVerifier( PublicKey legacyKey, TrustedKeys trusted, Function<UUID, MachineFingerprint> thisMachine,
                   LongSupplier clock ) {
    this.publicKey = legacyKey;
    this.trustedKeys = java.util.Objects.requireNonNull( trusted, "trusted" );
    this.thisMachine = thisMachine;
    this.clock = clock;
  }

  /** The keys v4 licenses may be signed with. */
  public TrustedKeys getTrustedKeys() {
    return trustedKeys;
  }

  /**
   * The keys {@link #LicenseVerifier()} trusts: the configured key, which also checks v1 to v3 licenses, or none.
   * Later keys are added here, so builds that trust them can ship before any license is signed with them.
   */
  static TrustedKeys builtInTrustedKeys() throws LicenseException {
    PublicKey configured = configuredPublicKey();
    return configured == null ? TrustedKeys.none() : TrustedKeys.of( configured );
  }

  /**
   * The key that checks the signature of {@code payload}: the one its key id names (v4), or the legacy key (v1 to
   * v3); null when a v4 license names a key this reader doesn't trust.
   */
  private PublicKey keyFor( LicensePayload payload ) {
    return payload.hasEntitlements() ? trustedKeys.find( payload.getKeyId() ).orElse( null ) : publicKey;
  }

  /**
   * Verifies what is installed on this machine: an activation (valid if genuine, unexpired and for this machine)
   * or an entitlement key (never valid on its own: NOT_ACTIVATED if genuine).
   */
  public LicenseValidationResult verify( String installed ) {
    if ( installed == null ) {
      return LicenseValidationResult.malformed( "License key is missing" );
    }
    if ( installed.trim().startsWith( Activation.PREFIX ) ) {
      try {
        return verify( Activation.decode( installed ) );
      } catch ( LicenseException e ) {
        return LicenseValidationResult.malformed( e.getMessage() );
      }
    }
    LicenseValidationResult entitlement = verifyEntitlement( installed );
    return entitlement.isValid() ? LicenseValidationResult.notActivated( entitlement.getPayload() ) : entitlement;
  }

  public LicenseValidationResult verify( Activation activation ) {
    try {
      PublicKey key = keyFor( activation.getLicense() );
      if ( key == null ) {
        return LicenseValidationResult.untrustedKey( activation.getLicense().getKeyId() );
      }
      if ( !activation.hasValidSignature( key ) ) {
        return LicenseValidationResult.invalidSignature();
      }
    } catch ( LicenseException e ) {
      return LicenseValidationResult.malformed( e.getMessage() );
    }
    LicensePayload license = activation.getLicense();
    if (license.isTrialPending()) return LicenseValidationResult.expired(license);
    if (license.hasEntitlements() && clock.getAsLong() + ISSUE_CLOCK_TOLERANCE_MILLIS < license.getIssuedAt())
      return LicenseValidationResult.malformed("Core entitlement is not yet active");
    boolean inGrace = false;
    if ( isExpired( license ) ) {
      if ( clock.getAsLong() >= graceEnds( license ) ) {
        return LicenseValidationResult.expired( license );
      }
      inGrace = true;
    }
    if ( activation.isBound() ) {
      String why = activation.getFingerprint().mismatch( thisMachine.apply( license.getLicenseId() ) );
      if ( why != null ) {
        return LicenseValidationResult.wrongMachine( activation, why );
      }
    }
    return inGrace ? LicenseValidationResult.validInGrace( activation, graceEnds( license ) )
      : LicenseValidationResult.valid( activation );
  }

  /** Verifies an entitlement key: genuine and unexpired. Says nothing about activation. */
  public LicenseValidationResult verifyEntitlement( String keyString ) {
    try {
      return verifyEntitlement( LicenseKey.decode( keyString ) );
    } catch ( LicenseException e ) {
      return LicenseValidationResult.malformed( e.getMessage() );
    }
  }

  public LicenseValidationResult verifyEntitlement( LicenseKey key ) {
    try {
      PublicKey publicKeyFor = keyFor( key.getPayload() );
      if ( publicKeyFor == null ) {
        return LicenseValidationResult.untrustedKey( key.getPayload().getKeyId() );
      }
      if ( !key.hasValidSignature( publicKeyFor ) ) {
        return LicenseValidationResult.invalidSignature();
      }
    } catch ( LicenseException e ) {
      return LicenseValidationResult.malformed( e.getMessage() );
    }
    LicensePayload payload = key.getPayload();
    return isExpired( payload ) ? LicenseValidationResult.expired( payload ) : LicenseValidationResult.valid( payload );
  }

  /** When the grace period of an expiring license ends (epoch millis). */
  public static long graceEnds( LicensePayload payload ) {
    return payload.getExpiresAt() + (payload.isTrial() ? 0 : GRACE_PERIOD_MILLIS);
  }

  private boolean isExpired( LicensePayload payload ) {
    return !payload.isPerpetual() && !payload.isTrialPending() && (payload.isTrial() ? payload.getExpiresAt() <= clock.getAsLong() : payload.getExpiresAt() < clock.getAsLong());
  }

  /**
   * The key named by {@value #PUBLIC_KEY_FILE_PROPERTY} or {@value #PUBLIC_KEY_FILE_ENV}, else the one at
   * {@value #PUBLIC_KEY_RESOURCE}; null when there is none. A configured file that can't be read is an error, not "no
   * key", so a wrong setting shows.
   */
  static PublicKey configuredPublicKey() throws LicenseException {
    String file = System.getProperty( PUBLIC_KEY_FILE_PROPERTY );
    if ( file == null || file.isBlank() ) {
      file = System.getenv( PUBLIC_KEY_FILE_ENV );
    }
    if ( file != null && !file.isBlank() ) {
      try {
        return publicKeyFromFile( java.nio.file.Files.readAllBytes( java.nio.file.Paths.get( file.trim() ) ) );
      } catch ( IOException e ) {
        throw new LicenseException( "Can't read the license public key file " + file.trim() + ": " + e.getMessage() );
      }
    }
    try ( InputStream in = LicenseVerifier.class.getResourceAsStream( PUBLIC_KEY_RESOURCE ) ) {
      return in == null ? null : publicKey( readAllBytes( in ) );
    } catch ( IOException e ) {
      throw new UncheckedIOException( e );
    }
  }

  /** A public key file: X.509 DER, or the same in PEM ("-----BEGIN PUBLIC KEY-----"). */
  static PublicKey publicKeyFromFile( byte[] content ) throws LicenseException {
    String text = new String( content, java.nio.charset.StandardCharsets.US_ASCII );
    if ( text.contains( "-----BEGIN PUBLIC KEY-----" ) ) {
      String b64 = text.replaceAll( "-----(BEGIN|END) PUBLIC KEY-----", "" ).replaceAll( "\\s", "" );
      try {
        return publicKey( java.util.Base64.getDecoder().decode( b64 ) );
      } catch ( IllegalArgumentException e ) {
        throw new LicenseException( "The license public key file isn't valid PEM" );
      }
    }
    return publicKey( content );
  }

  static PublicKey readPublicKey( String classpathResource ) throws LicenseException {
    byte[] der;
    try ( InputStream in = LicenseVerifier.class.getResourceAsStream( classpathResource ) ) {
      if ( in == null ) {
        throw new LicenseException( "License public key resource not found: " + classpathResource );
      }
      der = readAllBytes( in );
    } catch ( IOException e ) {
      throw new UncheckedIOException( e );
    }
    return publicKey( der );
  }

  /** An EC public key from its X.509 DER encoding. */
  public static PublicKey publicKey( byte[] der ) throws LicenseException {
    try {
      KeyFactory keyFactory = KeyFactory.getInstance( KEY_ALGORITHM );
      return keyFactory.generatePublic( new X509EncodedKeySpec( der ) );
    } catch ( NoSuchAlgorithmException | InvalidKeySpecException e ) {
      throw new LicenseException( "Could not load license public key", e );
    }
  }

  private static byte[] readAllBytes( InputStream in ) throws IOException {
    java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
    byte[] chunk = new byte[ 4096 ];
    int n;
    while ( ( n = in.read( chunk ) ) != -1 ) {
      buffer.write( chunk, 0, n );
    }
    return buffer.toByteArray();
  }
}
