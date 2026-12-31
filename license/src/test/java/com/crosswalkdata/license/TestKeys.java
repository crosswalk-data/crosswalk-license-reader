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

import java.io.InputStream;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * Test helper: the test-only key pair in test resources. Test JVMs carry its public half on the boot class path
 * ({@code license/src/test/dev-key}, root pom {@code license.test.key.argLine}), where the default verifier reads it
 * before the embedded production key, so tests exercise the default verification path end to end. No jar carries it.
 */
final class TestKeys {

  private static final String DEV_PRIVATE_KEY_RESOURCE = "/com/crosswalkdata/license/test-license-private-key.der";
  private static final String DEV_PUBLIC_KEY_RESOURCE = "/com/crosswalkdata/license/test-license-public-key.der";

  private TestKeys() {
  }

  /** The private key matching {@link #devPublicKey()}, the key the tests configure {@link LicenseVerifier} with. */
  static PrivateKey devPrivateKey() throws Exception {
    KeyFactory keyFactory = KeyFactory.getInstance( "EC" );
    return keyFactory.generatePrivate( new PKCS8EncodedKeySpec( readResource( DEV_PRIVATE_KEY_RESOURCE ) ) );
  }

  /** The public key the tests configure {@link LicenseVerifier} with. */
  static PublicKey devPublicKey() throws Exception {
    KeyFactory keyFactory = KeyFactory.getInstance( "EC" );
    return keyFactory.generatePublic( new X509EncodedKeySpec( readResource( DEV_PUBLIC_KEY_RESOURCE ) ) );
  }

  /**
   * The JVM option that makes a child process's default verifier read the test key, as this test JVM does: the same
   * boot class path folder.
   */
  static String keyFileArg() throws Exception {
    java.net.URL key = LicenseVerifier.class.getResource( LicenseVerifier.PUBLIC_KEY_RESOURCE );
    if ( key == null || !"file".equals( key.getProtocol() ) ) {
      throw new IllegalStateException( "The test JVM should read the test key from a folder on the boot class path "
        + "(-Xbootclasspath/a:<repo>/license/src/test/dev-key, root pom license.test.key.argLine), not " + key );
    }
    java.nio.file.Path folder = java.nio.file.Paths.get( key.toURI() );
    for ( int i = 0; i < 4; i++ ) {
      folder = folder.getParent();
    }
    return "-Xbootclasspath/a:" + folder;
  }

  /** The key id of {@link #devPublicKey()}: what v4 payloads signed with {@link #devPrivateKey()} name. */
  static String devKeyId() throws Exception {
    return TrustedKeys.idOf( devPublicKey() );
  }

  /** A v4 payload, named as signed by {@link #devPrivateKey()}. */
  static LicensePayload dev( LicensePayload v4 ) throws Exception {
    return v4.withKeyId( devKeyId() );
  }

  /** A fresh, unrelated EC public key — for negative "wrong signer" tests. */
  static PublicKey unrelatedPublicKey() throws NoSuchAlgorithmException {
    return generateUnrelatedKeyPair().getPublic();
  }

  /** The private half of a fresh, unrelated EC keypair — simulates a key not signed by us at all. */
  static PrivateKey unrelatedPrivateKeyForSigning() throws NoSuchAlgorithmException {
    return generateUnrelatedKeyPair().getPrivate();
  }

  private static java.security.KeyPair generateUnrelatedKeyPair() throws NoSuchAlgorithmException {
    KeyPairGenerator generator = KeyPairGenerator.getInstance( "EC" );
    generator.initialize( 256 );
    return generator.generateKeyPair();
  }

  private static byte[] readResource( String resource ) throws Exception {
    try ( InputStream in = TestKeys.class.getResourceAsStream( resource ) ) {
      if ( in == null ) {
        throw new IllegalStateException( "test resource missing: " + resource );
      }
      java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
      byte[] chunk = new byte[ 4096 ];
      int n;
      while ( ( n = in.read( chunk ) ) != -1 ) {
        buffer.write( chunk, 0, n );
      }
      return buffer.toByteArray();
    }
  }
}
