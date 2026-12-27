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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * TEST ONLY. Made the golden license files in {@code src/test/resources/com/crosswalkdata/license/golden} once; it is not
 * run by the build (its name doesn't end in Test). The golden files are stored byte for byte, so that later changes
 * to the license code can't silently change how licenses already issued are read.
 * <p>
 * It signs with a key pair made only for these tests. Its private half is kept outside every repository; only the
 * public half ({@code TEST-ONLY-public-key.der}) is stored with the golden files. It never uses the key built into
 * PDI, nor any production key.
 * <pre>
 *   java -cp target/classes:target/test-classes com.crosswalkdata.license.GoldenLicenseGenerator \
 *     &lt;private key file, made if missing&gt; &lt;output folder&gt; [--v4]
 * </pre>
 * With {@code --v4} it adds only the v4 files ({@code v4-*}), with the existing private key, and leaves every other
 * golden file alone: their checksums are appended to {@code SHA256SUMS}. It refuses to overwrite a file.
 * Running it again makes different signatures (ECDSA is randomized) and so different files: don't, unless the golden
 * files are deliberately replaced, and then say so in the review.
 */
public final class GoldenLicenseGenerator {

  private static final String CUSTOMER = GoldenLicenses.CUSTOMER;
  private static final String EDITION = GoldenLicenses.EDITION;
  private static final long T = GoldenLicenses.T;
  private static final long DAY = GoldenLicenses.DAY;
  private static final long ISSUED = GoldenLicenses.ISSUED;
  private static final long FAR = GoldenLicenses.FAR;

  private final PrivateKey key;
  private final Map<String, String> files = new LinkedHashMap<>();

  private GoldenLicenseGenerator( PrivateKey key ) {
    this.key = key;
  }

  public static void main( String[] args ) throws Exception {
    boolean v4Only = args.length == 3 && args[ 2 ].equals( "--v4" );
    if ( args.length != 2 && !v4Only ) {
      System.err.println( "usage: GoldenLicenseGenerator <private key file> <output folder> [--v4]" );
      System.exit( 2 );
    }
    Path keyFile = Paths.get( args[ 0 ] );
    Path out = Paths.get( args[ 1 ] );
    Files.createDirectories( out );
    PrivateKey privateKey;
    if ( v4Only ) {
      PrivateKey existing = KeyFactory.getInstance( "EC" ).generatePrivate(
        new PKCS8EncodedKeySpec( Files.readAllBytes( keyFile ) ) );
      GoldenLicenseGenerator g = new GoldenLicenseGenerator( existing );
      g.generateV4();
      StringBuilder sums = new StringBuilder();
      for ( Map.Entry<String, String> f : g.files.entrySet() ) {
        Path file = out.resolve( f.getKey() );
        if ( Files.exists( file ) ) {
          throw new IllegalStateException( file + " exists: golden files are never replaced" );
        }
        byte[] bytes = f.getValue().getBytes( StandardCharsets.US_ASCII );
        Files.write( file, bytes );
        sums.append( sha256( bytes ) ).append( "  " ).append( f.getKey() ).append( '\n' );
      }
      Files.write( out.resolve( "SHA256SUMS" ), sums.toString().getBytes( StandardCharsets.US_ASCII ),
        java.nio.file.StandardOpenOption.APPEND );
      System.out.println( "added " + g.files.size() + " v4 golden files to " + out );
      return;
    }
    if ( Files.exists( keyFile ) ) {
      privateKey = KeyFactory.getInstance( "EC" ).generatePrivate(
        new PKCS8EncodedKeySpec( Files.readAllBytes( keyFile ) ) );
    } else {
      KeyPairGenerator generator = KeyPairGenerator.getInstance( "EC" );
      generator.initialize( 256 );
      KeyPair pair = generator.generateKeyPair();
      Files.createDirectories( keyFile.getParent() );
      Files.write( keyFile, pair.getPrivate().getEncoded() );
      Files.setPosixFilePermissions( keyFile, PosixFilePermissions.fromString( "rw-------" ) );
      Files.write( out.resolve( "TEST-ONLY-public-key.der" ), pair.getPublic().getEncoded() );
      privateKey = pair.getPrivate();
    }
    GoldenLicenseGenerator g = new GoldenLicenseGenerator( privateKey );
    g.generate();
    StringBuilder sums = new StringBuilder();
    for ( Map.Entry<String, String> f : g.files.entrySet() ) {
      byte[] bytes = f.getValue().getBytes( StandardCharsets.US_ASCII );
      Files.write( out.resolve( f.getKey() ), bytes );
      sums.append( sha256( bytes ) ).append( "  " ).append( f.getKey() ).append( '\n' );
    }
    Files.write( out.resolve( "SHA256SUMS" ), sums.toString().getBytes( StandardCharsets.US_ASCII ) );
    System.out.println( "wrote " + g.files.size() + " golden files to " + out );
  }

  private void generate() throws Exception {
    InstanceLimit folder3 = InstanceLimit.of( 3, InstanceLimit.Counting.FOLDER, false );
    InstanceLimit trialLimit = InstanceLimit.of( 1, InstanceLimit.Counting.FOLDER, false );

    // v1: no instance limit
    LicensePayload v1 = new LicensePayload( GoldenLicenses.id( 1 ), CUSTOMER, EDITION, ISSUED, FAR );
    LicensePayload v1Perpetual = new LicensePayload( GoldenLicenses.id( 2 ), CUSTOMER, EDITION, ISSUED, 0 );
    // v2: limit of 3 PDI processes, counted in a shared folder
    LicensePayload v2 = new LicensePayload( GoldenLicenses.id( 3 ), CUSTOMER, EDITION, ISSUED, FAR, folder3 );
    // v3: a trial, as issued (pending its first activation), and started
    LicensePayload v3Pending = LicensePayload.trial( GoldenLicenses.id( 4 ), CUSTOMER, EDITION, ISSUED, 0, trialLimit );
    LicensePayload v3Running = v3Pending.startTrial( T - 10 * DAY );
    LicensePayload v3Ended = LicensePayload.trial( GoldenLicenses.id( 5 ), CUSTOMER, EDITION, ISSUED, 0, trialLimit )
      .startTrial( T - 31 * DAY );
    // ended 30 days before T: past the 14-day grace
    LicensePayload v1Expired = new LicensePayload( GoldenLicenses.id( 6 ), CUSTOMER, EDITION, ISSUED - 400 * DAY, T - 30 * DAY );
    // ended 5 days before T: in the 14-day grace until T + 9 days
    LicensePayload v1Grace = new LicensePayload( GoldenLicenses.id( 7 ), CUSTOMER, EDITION, ISSUED - 400 * DAY, T - 5 * DAY );
    LicensePayload v2Grace = new LicensePayload( GoldenLicenses.id( 8 ), CUSTOMER, EDITION, ISSUED - 400 * DAY, T - 5 * DAY,
      folder3 );

    MachineFingerprint m1 = MachineFingerprint.of( GoldenLicenses.id( 1 ), GoldenLicenses.goldenMachine() );
    // how the golden machine is hashed for license 1: freezes the fingerprint
    files.put( "golden-machine.fingerprint", m1.encode() + "\n" );

    key( "v1-key.txt", v1 );
    key( "v1-perpetual-key.txt", v1Perpetual );
    key( "v2-key.txt", v2 );
    key( "v3-trial-key.txt", v3Pending );

    activation( "v1-bound.helixact", v1, 101, ISSUED + DAY, m1 );
    activation( "v1-unbound.helixact", v1, 102, ISSUED + DAY, null );
    activation( "v1-perpetual-bound.helixact", v1Perpetual, 103, ISSUED + DAY,
      MachineFingerprint.of( GoldenLicenses.id( 2 ), GoldenLicenses.goldenMachine() ) );
    activation( "v2-bound.helixact", v2, 104, ISSUED + DAY, MachineFingerprint.of( GoldenLicenses.id( 3 ), GoldenLicenses.goldenMachine() ) );
    activation( "v2-unbound.helixact", v2, 105, ISSUED + DAY, null );
    activation( "v3-trial-bound.helixact", v3Running, 106, T - 10 * DAY,
      MachineFingerprint.of( GoldenLicenses.id( 4 ), GoldenLicenses.goldenMachine() ) );
    activation( "v3-trial-unbound.helixact", v3Running, 107, T - 10 * DAY, null );
    activation( "v3-trial-ended-bound.helixact", v3Ended, 108, T - 31 * DAY,
      MachineFingerprint.of( GoldenLicenses.id( 5 ), GoldenLicenses.goldenMachine() ) );
    activation( "v1-expired-unbound.helixact", v1Expired, 109, ISSUED - 399 * DAY, null );
    activation( "v1-grace-unbound.helixact", v1Grace, 110, ISSUED - 399 * DAY, null );
    activation( "v2-grace-bound.helixact", v2Grace, 111, ISSUED - 399 * DAY,
      MachineFingerprint.of( GoldenLicenses.id( 8 ), GoldenLicenses.goldenMachine() ) );

    // signed by the test key, then one letter of the customer changed: the signature no longer matches
    files.put( "v1-bad-signature-bound.helixact", tamper( files.get( "v1-bound.helixact" ), Activation.PREFIX ) );
    files.put( "v2-bad-signature-key.txt", tamper( files.get( "v2-key.txt" ), LicenseKey.PREFIX ) );

    // correctly signed, but with a payload version no PDI knows (9): must be refused, never guessed at
    byte[] unknown = v1.toBytes();
    unknown[ 0 ] = 9;
    files.put( "v9-unknown-version-key.txt", Codec.toText( LicenseKey.PREFIX,
      Codec.envelope( LicenseKey.KEY_FORMAT_VERSION, unknown, Codec.sign( unknown, key ) ) ) + "\n" );

    // the unsigned codes a customer carries: the request for v1-key from the golden machine, and a release code
    files.put( "v1-key.request", new ActivationRequest( LicenseKey.sign( v1, key ), m1, ISSUED + DAY ).encode()
      + "\n" );
    files.put( "v1-bound.release", new ReleaseCode( GoldenLicenses.id( 1 ), GoldenLicenses.id( 101 ), T ).encode() + "\n" );
  }

  /**
   * The final v4 format (docs/licensing/license-format-v4.md), added on 2026-12-22: PDI with a counted plugin, Helix
   * without PDI, a license in its grace period, a trial, a changed signature, and a license signed by a key the test
   * key list doesn't hold (a key made for the moment and thrown away).
   */
  private void generateV4() throws Exception {
    String keyId = TrustedKeys.idOf( GoldenLicenses.testPublicKey() );
    UUID org = GoldenLicenses.id( 901 );
    EntitlementId plugin = EntitlementId.of( "plugin.example" );
    LicensePayload pdi = LicensePayload.withEntitlements( GoldenLicenses.id( 21 ), CUSTOMER, EDITION, ISSUED, FAR,
      InstanceLimit.of( 3, InstanceLimit.Counting.FOLDER, false ), false, org, 1, Arrays.asList(
        new EntitlementGrant( EntitlementId.CORE, ISSUED, FAR ),
        new EntitlementGrant( plugin, ISSUED, 0, 10, "machines" ) ) ).withKeyId( keyId );
    LicensePayload helix = LicensePayload.withEntitlements( GoldenLicenses.id( 22 ), CUSTOMER, EDITION, ISSUED, FAR,
      InstanceLimit.NONE, false, org, 1, Arrays.asList(
        new EntitlementGrant( EntitlementId.HELIX_CORE, ISSUED, FAR, 3, "workers" ),
        new EntitlementGrant( EntitlementId.of( "helix.studio-reporting" ), ISSUED, 0 ),
        new EntitlementGrant( plugin, ISSUED, 0, 10, "machines" ) ) ).withKeyId( keyId );
    // ended 5 days before T: in the 14-day grace; plugin.short ended 20 days before T, before the license
    LicensePayload grace = LicensePayload.withEntitlements( GoldenLicenses.id( 23 ), CUSTOMER, EDITION, ISSUED - 400 * DAY,
      T - 5 * DAY, InstanceLimit.NONE, false, org, 2, Arrays.asList(
        new EntitlementGrant( EntitlementId.CORE, ISSUED - 400 * DAY, T - 5 * DAY ),
        new EntitlementGrant( plugin, ISSUED - 400 * DAY, 0 ),
        new EntitlementGrant( EntitlementId.of( "plugin.short" ), ISSUED - 400 * DAY, T - 20 * DAY ) ) ).withKeyId( keyId );
    LicensePayload trial = LicensePayload.withEntitlements( GoldenLicenses.id( 24 ), CUSTOMER, EDITION, ISSUED, 0,
      InstanceLimit.of( 1, InstanceLimit.Counting.FOLDER, false ), true, GoldenLicenses.id( 902 ), 1, Arrays.asList(
        new EntitlementGrant( EntitlementId.HELIX_CORE, ISSUED, 0 ), new EntitlementGrant( plugin, ISSUED, 0 ) ) )
      .withKeyId( keyId );

    key( "v4-pdi-key.txt", pdi );
    activation( "v4-pdi-bound.helixact", pdi, 121, ISSUED + DAY,
      MachineFingerprint.of( GoldenLicenses.id( 21 ), GoldenLicenses.goldenMachine() ) );
    key( "v4-helix-key.txt", helix );
    activation( "v4-helix-unbound.helixact", helix, 122, ISSUED + DAY, null );
    activation( "v4-grace-unbound.helixact", grace, 123, ISSUED - 399 * DAY, null );
    key( "v4-trial-key.txt", trial );
    activation( "v4-trial-unbound.helixact", trial.startTrial( T - 10 * DAY ), 124, T - 10 * DAY, null );
    files.put( "v4-bad-signature-key.txt", tamper( files.get( "v4-pdi-key.txt" ), LicenseKey.PREFIX ) );

    // signed by a key the test key list doesn't hold, naming that key
    KeyPairGenerator generator = KeyPairGenerator.getInstance( "EC" );
    generator.initialize( 256 );
    KeyPair other = generator.generateKeyPair();
    files.put( "v4-unknown-key-key.txt", LicenseKey.sign( pdi.withKeyId( TrustedKeys.idOf( other.getPublic() ) ),
      other.getPrivate() ).encode() + "\n" );
  }

  private void key( String name, LicensePayload payload ) throws LicenseException {
    files.put( name, LicenseKey.sign( payload, key ).encode() + "\n" );
  }

  private void activation( String name, LicensePayload payload, int activationId, long activatedAt,
                           MachineFingerprint fingerprint ) throws LicenseException {
    files.put( name, Activation.sign( payload, GoldenLicenses.id( activationId ), activatedAt, fingerprint, key ).encode() + "\n" );
  }

  /** Changes the last letter of the customer name inside the signed bytes ('r' to 's'). */
  private static String tamper( String text, String prefix ) {
    byte[] raw = Base64.getUrlDecoder().decode( text.trim().substring( prefix.length() ) );
    byte[] customer = CUSTOMER.getBytes( StandardCharsets.UTF_8 );
    int at = indexOf( raw, customer );
    if ( at < 0 ) {
      throw new IllegalStateException( "customer not found in " + prefix );
    }
    raw[ at + customer.length - 1 ] = (byte) 's';
    return Codec.toText( prefix, raw ) + "\n";
  }

  private static int indexOf( byte[] haystack, byte[] needle ) {
    outer:
    for ( int i = 0; i <= haystack.length - needle.length; i++ ) {
      for ( int j = 0; j < needle.length; j++ ) {
        if ( haystack[ i + j ] != needle[ j ] ) {
          continue outer;
        }
      }
      return i;
    }
    return -1;
  }

  private static String sha256( byte[] bytes ) throws Exception {
    StringBuilder hex = new StringBuilder();
    for ( byte b : MessageDigest.getInstance( "SHA-256" ).digest( bytes ) ) {
      hex.append( String.format( "%02x", b ) );
    }
    return hex.toString();
  }
}
