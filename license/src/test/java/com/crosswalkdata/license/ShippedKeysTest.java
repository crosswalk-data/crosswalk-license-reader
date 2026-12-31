/*
 * Copyright (c) 2026 CrossWalk Data. All rights reserved.
 */
package com.crosswalkdata.license;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.stream.Stream;
import org.junit.Assume;
import org.junit.Test;

/**
 * What the library ships (its main classes and resources, the content of its jar): the production license public key
 * and no other key. The default verifier trusts only that key; the tests bring their own test-only key pair, whose
 * public half test JVMs read first from the boot class path ({@link TestKeys}).
 */
public class ShippedKeysTest {

  /** The SHA-256 of the production license public key (X.509 DER), the same key PDI embeds. */
  static final String PRODUCTION_KEY_SHA256 = "1d29ff2ad69b76631f36055228fa9bd24f78461e523b74a9340692ac5666cbc0";

  /** The names a host used to configure another key with; the reader reads neither. */
  private static final String OLD_KEY_FILE_PROPERTY = "crosswalk.license.publicKeyFile";
  private static final String OLD_KEY_FILE_ENV = "CROSSWALK_LICENSE_PUBLIC_KEY_FILE";

  /** The main classes folder: what goes into the jar. */
  private static Path shipped() throws Exception {
    Path classes = Paths.get( LicenseVerifier.class.getProtectionDomain().getCodeSource().getLocation().toURI() );
    Assume.assumeTrue( "the library's classes are not in a folder", Files.isDirectory( classes ) );
    return classes;
  }

  /** The test resources folder: the test classes folder's resources. */
  private static Path testResources() throws Exception {
    return Paths.get( ShippedKeysTest.class.getResource( "/com/crosswalkdata/license/test-license-public-key.der" )
      .toURI() ).getParent().getParent().getParent().getParent();
  }

  private static List<Path> files( Path root ) throws Exception {
    try ( Stream<Path> walk = Files.walk( root ) ) {
      return walk.filter( Files::isRegularFile ).filter( p -> !p.toString().endsWith( ".class" ) ).toList();
    }
  }

  private static PublicKey asPublicKey( byte[] content ) {
    try {
      return LicenseVerifier.publicKey( content );
    } catch ( Exception notAKey ) {
      return null;
    }
  }

  private static boolean isPrivateKey( byte[] content ) {
    try {
      KeyFactory.getInstance( "EC" ).generatePrivate( new PKCS8EncodedKeySpec( content ) );
      return true;
    } catch ( Exception notAKey ) {
      String text = new String( content, java.nio.charset.StandardCharsets.US_ASCII );
      return text.contains( "PRIVATE KEY-----" );
    }
  }

  /** The key ids of every public key in the test resources (the test pair, the golden files' key). */
  private static List<String> testKeyIds() throws Exception {
    List<String> ids = new ArrayList<>();
    for ( Path p : files( testResources() ) ) {
      PublicKey k = asPublicKey( Files.readAllBytes( p ) );
      if ( k != null ) {
        ids.add( TrustedKeys.idOf( k ) );
      }
    }
    assertTrue( "the test resources hold the test key", ids.contains( TestKeys.devKeyId() ) );
    return ids;
  }

  @Test
  public void theLibraryShipsNoPrivateKey() throws Exception {
    List<String> found = new ArrayList<>();
    for ( Path p : files( shipped() ) ) {
      if ( isPrivateKey( Files.readAllBytes( p ) ) ) {
        found.add( shipped().relativize( p ).toString() );
      }
    }
    assertEquals( "private keys in the library", List.of(), found );
  }

  @Test
  public void theLibraryShipsNoKeyTheTestsUse() throws Exception {
    List<String> testKeys = testKeyIds();
    List<String> found = new ArrayList<>();
    for ( Path p : files( shipped() ) ) {
      PublicKey k = asPublicKey( Files.readAllBytes( p ) );
      if ( k != null && testKeys.contains( TrustedKeys.idOf( k ) ) ) {
        found.add( shipped().relativize( p ) + " (" + TrustedKeys.idOf( k ) + ")" );
      }
    }
    assertEquals( "keys in the library that the tests also use", List.of(), found );
  }

  @Test
  public void aPublicKeyShipsOnlyAtTheReleaseKeyPath() throws Exception {
    String release = LicenseVerifier.PUBLIC_KEY_RESOURCE.substring( 1 );
    List<String> found = new ArrayList<>();
    for ( Path p : files( shipped() ) ) {
      String name = shipped().relativize( p ).toString().replace( java.io.File.separatorChar, '/' );
      if ( !name.equals( release ) && asPublicKey( Files.readAllBytes( p ) ) != null ) {
        found.add( name );
      }
    }
    assertEquals( "public keys in the library outside " + release, List.of(), found );
  }

  private static String sha256( byte[] bytes ) throws Exception {
    StringBuilder hex = new StringBuilder();
    for ( byte b : MessageDigest.getInstance( "SHA-256" ).digest( bytes ) ) {
      hex.append( String.format( "%02x", b ) );
    }
    return hex.toString();
  }

  /** The embedded key as the jar carries it (the main classes folder), whatever the test boot class path says. */
  private static byte[] embedded() throws Exception {
    Path key = shipped().resolve( LicenseVerifier.PUBLIC_KEY_RESOURCE.substring( 1 ) );
    assertTrue( "the library embeds " + key, Files.isRegularFile( key ) );
    return Files.readAllBytes( key );
  }

  private static LicensePayload payload() {
    long now = System.currentTimeMillis();
    return new LicensePayload( UUID.randomUUID(), "Acme", "ce", now, now + 86_400_000L );
  }

  @Test
  public void theEmbeddedKeyIsTheProductionKey() throws Exception {
    byte[] der = embedded();
    assertEquals( PRODUCTION_KEY_SHA256, sha256( der ) );
    assertEquals( 91, der.length );
    assertEquals( "EC", LicenseVerifier.publicKey( der ).getAlgorithm() );
    assertFalse( "the production key is a test key",
      testKeyIds().contains( TrustedKeys.idOf( LicenseVerifier.publicKey( der ) ) ) );
  }

  @Test
  public void theProductionKeyRefusesALicenseTheTestKeySigned() throws Exception {
    LicenseVerifier production = new LicenseVerifier( LicenseVerifier.publicKey( embedded() ) );
    LicenseValidationResult r = production.verifyEntitlement( LicenseKey.sign( payload(), TestKeys.devPrivateKey() ) );
    assertEquals( LicenseValidationResult.Status.INVALID_SIGNATURE, r.getStatus() );
    assertFalse( r.isValid() );
  }

  @Test
  public void theTestJvmReadsTheTestKeyBeforeTheEmbeddedOne() throws Exception {
    LicenseValidationResult r = new LicenseVerifier().verifyEntitlement( LicenseKey.sign( payload(),
      TestKeys.devPrivateKey() ) );
    assertTrue( "The default verifier should read the test key in tests: the surefire argLine must carry "
      + "-Xbootclasspath/a:<repo>/license/src/test/dev-key (license.test.key.argLine in the root pom). Running this "
      + "test from an IDE needs the same VM option. " + r.getMessage(), r.isValid() );
    assertNotEquals( PRODUCTION_KEY_SHA256, sha256( TestKeys.devPublicKey().getEncoded() ) );
  }

  /**
   * A JVM without the test boot class path, given another key by the property and the environment variable hosts used
   * before: its default verifier still trusts only the embedded production key.
   */
  @Test
  public void theDefaultVerifierTrustsOnlyTheEmbeddedKeyWhateverTheConfiguration() throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance( "EC" );
    generator.initialize( new ECGenParameterSpec( "secp256r1" ) );
    KeyPair other = generator.generateKeyPair();
    Path keyFile = Files.createTempFile( "other-license-key", ".der" );
    Path licenseFile = Files.createTempFile( "other-license", ".txt" );
    try {
      Files.write( keyFile, other.getPublic().getEncoded() );
      Files.write( licenseFile, LicenseKey.sign( payload(), other.getPrivate() ).encode()
        .getBytes( StandardCharsets.US_ASCII ) );
      ProcessBuilder builder = new ProcessBuilder( System.getProperty( "java.home" ) + "/bin/java",
        "-D" + OLD_KEY_FILE_PROPERTY + "=" + keyFile, "-cp", System.getProperty( "java.class.path" ),
        DefaultKeyProbe.class.getName(), licenseFile.toString() ).redirectErrorStream( true );
      builder.environment().put( OLD_KEY_FILE_ENV, keyFile.toString() );
      Process process = builder.start();
      try {
        assertTrue( "the probe did not finish", process.waitFor( 30, TimeUnit.SECONDS ) );
        String out = new String( process.getInputStream().readAllBytes(), StandardCharsets.UTF_8 ).trim();
        assertEquals( out, 0, process.exitValue() );
        String productionId = TrustedKeys.idOf( LicenseVerifier.publicKey( embedded() ) );
        assertEquals( "[" + productionId + "] INVALID_SIGNATURE", out );
      } finally {
        process.destroyForcibly();
      }
    } finally {
      Files.deleteIfExists( keyFile );
      Files.deleteIfExists( licenseFile );
    }
  }

  /** Prints the default verifier's trusted key ids and what it says about the license in the file named. */
  public static class DefaultKeyProbe {
    public static void main( String[] args ) throws Exception {
      String license = new String( Files.readAllBytes( Paths.get( args[ 0 ] ) ), StandardCharsets.US_ASCII ).trim();
      LicenseVerifier verifier = new LicenseVerifier();
      System.out.println( verifier.getTrustedKeys().ids() + " " + verifier.verifyEntitlement( license ).getStatus() );
    }
  }
}
