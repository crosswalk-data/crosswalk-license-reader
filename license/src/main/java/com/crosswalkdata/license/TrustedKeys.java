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

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The public keys a reader accepts license signatures from, each known by its key id.
 * <p>
 * A v4 license names the key that signed it (its key id, inside the signed bytes); the reader looks the id up here and
 * checks the signature with that key only. Licenses in formats v1 to v3 name no key: they are checked exactly as
 * before, against the reader's single legacy key ({@link LicenseVerifier}), never against the others in this list.
 * <p>
 * A key id is derived from the public key itself: {@code k} followed by the first 8 bytes of the SHA-256 of its X.509
 * DER encoding, in lower-case hex ({@code k0123456789abcdef}). So the id can't disagree with the key, and the issuer
 * finds the id of the key it signs with by trying its private key against this list ({@link #idOf(PrivateKey)}).
 */
public final class TrustedKeys {

  /** Length of a key id in characters: {@code k} and 16 hex digits. */
  public static final int KEY_ID_LENGTH = 17;

  private final Map<String, PublicKey> keys;

  private TrustedKeys( Map<String, PublicKey> keys ) {
    this.keys = Collections.unmodifiableMap( keys );
  }

  /** No trusted key: every license is reported as signed by an untrusted key. */
  public static TrustedKeys none() {
    return new TrustedKeys( new LinkedHashMap<>() );
  }

  /** A list holding these keys (at least one), in this order. */
  public static TrustedKeys of( PublicKey... keys ) {
    return of( java.util.Arrays.asList( keys ) );
  }

  public static TrustedKeys of( List<PublicKey> keys ) {
    if ( keys == null || keys.isEmpty() ) {
      throw new IllegalArgumentException( "At least one trusted key is needed" );
    }
    Map<String, PublicKey> byId = new LinkedHashMap<>();
    for ( PublicKey key : keys ) {
      byId.putIfAbsent( idOf( key ), key );
    }
    return new TrustedKeys( byId );
  }

  /** The key id of a public key (see the class description). */
  public static String idOf( PublicKey key ) {
    try {
      byte[] hash = MessageDigest.getInstance( "SHA-256" ).digest( key.getEncoded() );
      StringBuilder id = new StringBuilder( "k" );
      for ( int i = 0; i < 8; i++ ) {
        id.append( String.format( "%02x", hash[ i ] ) );
      }
      return id.toString();
    } catch ( GeneralSecurityException e ) {
      throw new IllegalStateException( "SHA-256 unavailable", e );
    }
  }

  /** Whether {@code id} has the form of a key id; says nothing about whether it is trusted. */
  public static boolean isKeyId( String id ) {
    return id != null && id.matches( "k[0-9a-f]{16}" );
  }

  /** The trusted key with this id. */
  public Optional<PublicKey> find( String keyId ) {
    return Optional.ofNullable( keyId == null ? null : keys.get( keyId ) );
  }

  /** The ids of the trusted keys, in order. */
  public List<String> ids() {
    return new ArrayList<>( keys.keySet() );
  }

  /**
   * The id of the trusted key whose private half {@code privateKey} is, found by signing a test text with it and
   * checking that signature with each trusted key; empty when none matches.
   */
  public Optional<String> idOf( PrivateKey privateKey ) throws LicenseException {
    byte[] probe = "key id probe".getBytes( java.nio.charset.StandardCharsets.US_ASCII );
    byte[] signature = Codec.sign( probe, privateKey );
    for ( Map.Entry<String, PublicKey> key : keys.entrySet() ) {
      if ( Codec.verify( probe, signature, key.getValue() ) ) {
        return Optional.of( key.getKey() );
      }
    }
    return Optional.empty();
  }

  @Override
  public String toString() {
    return "TrustedKeys" + keys.keySet();
  }
}
