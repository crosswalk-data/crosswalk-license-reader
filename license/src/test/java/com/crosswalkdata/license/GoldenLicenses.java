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
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * TEST ONLY. What the golden license files ({@code golden/README.md}) were made with: the made-up machine, the ids,
 * the times, and the test public key that verifies them. Shared by the golden tests and the generator.
 */
final class GoldenLicenses {

  static final String FOLDER = "/com/crosswalkdata/license/golden/";
  static final String CUSTOMER = "TEST-ONLY Golden Customer";
  static final String EDITION = "ee";
  /** The time the golden tests check at: 2027-06-01T00:00:00Z. */
  static final long T = 1811808000000L;
  static final long DAY = 24L * 60 * 60 * 1000;
  /** Issued 2026-12-01T00:00:00Z. */
  static final long ISSUED = 1796083200000L;
  /** A term ending 2099-01-01T00:00:00Z. */
  static final long FAR = 4070908800000L;

  private GoldenLicenses() {
  }

  /** The machine bound activations are for (made-up values, not a real machine). */
  static MachineInfo goldenMachine() {
    List<String> macs = new ArrayList<>();
    macs.add( "02:00:5e:10:00:01" );
    return new MachineInfo( "linux", "test-only-machine-id-0001", "test-only-host", macs );
  }

  /** Another machine: same operating system, nothing else in common. */
  static MachineInfo otherMachine() {
    List<String> macs = new ArrayList<>();
    macs.add( "02:00:5e:10:00:99" );
    return new MachineInfo( "linux", "test-only-machine-id-0099", "test-only-other-host", macs );
  }

  static UUID id( int n ) {
    return UUID.fromString( String.format( "7e570000-0000-4000-8000-%012d", n ) );
  }

  /** The public half of the key pair made only for these tests. */
  static PublicKey testPublicKey() throws Exception {
    return KeyFactory.getInstance( "EC" ).generatePublic( new X509EncodedKeySpec( bytes( "TEST-ONLY-public-key.der" ) ) );
  }

  static byte[] bytes( String name ) throws Exception {
    try ( InputStream in = GoldenLicenses.class.getResourceAsStream( FOLDER + name ) ) {
      if ( in == null ) {
        throw new IllegalStateException( "golden file missing: " + name );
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

  static String text( String name ) throws Exception {
    return new String( bytes( name ), StandardCharsets.UTF_8 );
  }

  /** Rows of expected.tsv: file, check, clock, machine, outcome. */
  static List<String[]> expectations() throws Exception {
    List<String[]> rows = new ArrayList<>();
    for ( String line : lines( "expected.tsv" ) ) {
      String[] row = line.split( "\t", 5 );
      if ( row.length != 5 ) {
        throw new IllegalStateException( "expected.tsv: 5 columns expected in: " + line );
      }
      rows.add( row );
    }
    return rows;
  }

  static List<String> lines( String name ) throws Exception {
    List<String> out = new ArrayList<>();
    for ( String line : GoldenLicenses.text( name ).split( "\n" ) ) {
      if ( !line.trim().isEmpty() && !line.startsWith( "#" ) ) {
        out.add( line );
      }
    }
    return out;
  }
}
