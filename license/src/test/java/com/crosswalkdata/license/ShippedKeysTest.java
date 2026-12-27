/*
 * Copyright (c) 2026 CrossWalk Data. All rights reserved.
 */
package com.crosswalkdata.license;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.Assume;
import org.junit.Test;

/**
 * What the library ships (its main classes and resources, the content of its jar) holds no key that the tests use:
 * trusted keys come from configuration, and the tests bring their own key pair in test resources.
 */
public class ShippedKeysTest {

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
      return LicenseVerifier.publicKeyFromFile( content );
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

  @Test
  public void withoutConfigurationNoKeyIsTrusted() throws Exception {
    Assume.assumeTrue( "the environment names a key file", System.getenv( LicenseVerifier.PUBLIC_KEY_FILE_ENV ) == null );
    String before = System.getProperty( LicenseVerifier.PUBLIC_KEY_FILE_PROPERTY );
    System.clearProperty( LicenseVerifier.PUBLIC_KEY_FILE_PROPERTY );
    try {
      // a release may ship the real key at the resource path; it must not be one the tests use
      PublicKey shippedKey = LicenseVerifier.configuredPublicKey();
      if ( shippedKey != null ) {
        assertFalse( "the shipped key is a test key", testKeyIds().contains( TrustedKeys.idOf( shippedKey ) ) );
        return;
      }
      assertNull( shippedKey );
      assertEquals( List.of(), LicenseVerifier.builtInTrustedKeys().ids() );
      // a license the test key signed reads as not genuine: the default verifier trusts no key
      long now = System.currentTimeMillis();
      LicensePayload p = new LicensePayload( java.util.UUID.randomUUID(), "Acme", "ce", now, now + 86_400_000L );
      LicenseValidationResult r = new LicenseVerifier().verifyEntitlement( LicenseKey.sign( p, TestKeys.devPrivateKey() ) );
      assertEquals( LicenseValidationResult.Status.INVALID_SIGNATURE, r.getStatus() );
      assertFalse( r.isValid() );
    } finally {
      if ( before != null ) {
        System.setProperty( LicenseVerifier.PUBLIC_KEY_FILE_PROPERTY, before );
      }
    }
  }
}
