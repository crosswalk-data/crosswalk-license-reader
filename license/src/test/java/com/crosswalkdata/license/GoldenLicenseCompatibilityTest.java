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

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Freezes how licenses already issued are read: every golden file ({@code golden/README.md}) must give exactly the
 * outcome stored in {@code golden/expected.tsv}: accepted or refused, the reason, the grace period, the trial end and
 * the process limit. A failure here means a change would treat existing customers' licenses differently. Don't update
 * the expectations to make it pass without deciding that this is intended.
 * <p>
 * Run with {@code -Dgolden.print=true} to print what this code reads, in the format of {@code expected.tsv}.
 */
public class GoldenLicenseCompatibilityTest {

  @Test
  public void everyGoldenFileReadsAsExpected() throws Exception {
    PublicKey key = GoldenLicenses.testPublicKey();
    List<String> mismatches = new ArrayList<>();
    StringBuilder actualTable = new StringBuilder();
    for ( String[] row : GoldenLicenses.expectations() ) {
      String actual = GoldenObservation.observe( row[ 0 ], row[ 1 ], row[ 2 ], row[ 3 ], key );
      actualTable.append( String.join( "\t", row[ 0 ], row[ 1 ], row[ 2 ], row[ 3 ], actual ) ).append( '\n' );
      if ( !actual.equals( row[ 4 ] ) ) {
        mismatches.add( row[ 0 ] + " " + row[ 1 ] + " at " + row[ 2 ] + " on the " + row[ 3 ] + " machine\n  expected: "
          + row[ 4 ] + "\n  actual:   " + actual );
      }
    }
    if ( Boolean.getBoolean( "golden.print" ) ) {
      System.out.print( actualTable );
    }
    if ( !mismatches.isEmpty() ) {
      fail( mismatches.size() + " golden license(s) are read differently than before:\n" + String.join( "\n",
        mismatches ) );
    }
  }

  @Test
  public void everyGoldenFileIsChecked() throws Exception {
    Set<String> checked = new LinkedHashSet<>();
    for ( String[] row : GoldenLicenses.expectations() ) {
      checked.add( row[ 0 ] );
    }
    for ( String file : goldenFiles() ) {
      assertTrue( file + " has no expectation in expected.tsv", checked.contains( file ) );
    }
  }

  /** The golden files are what was issued: they must never be regenerated or edited by accident. */
  @Test
  public void goldenFilesAreUnchanged() throws Exception {
    for ( String line : GoldenLicenses.lines( "SHA256SUMS" ) ) {
      String[] parts = line.split( "  ", 2 );
      assertEquals( parts[ 1 ] + " was changed", parts[ 0 ], sha256( GoldenLicenses.bytes( parts[ 1 ] ) ) );
    }
  }

  /**
   * The signature covers bytes the reader writes again from what it decoded: every golden file this code can decode
   * must encode back to the very same text, else genuine licenses would stop verifying.
   */
  @Test
  public void decodedFilesEncodeBackByteForByte() throws Exception {
    int roundTrips = 0;
    for ( String file : goldenFiles() ) {
      String text = GoldenLicenses.text( file );
      String again;
      try {
        if ( text.startsWith( Activation.PREFIX ) ) {
          again = Activation.decode( text ).encode();
        } else if ( text.startsWith( ActivationRequest.PREFIX ) ) {
          again = ActivationRequest.decode( text ).encode();
        } else if ( text.startsWith( ReleaseCode.PREFIX ) ) {
          again = ReleaseCode.decode( text ).encode();
        } else {
          again = LicenseKey.decode( text ).encode();
        }
      } catch ( LicenseException e ) {
        continue;   // refused: its refusal is in expected.tsv
      }
      assertEquals( file, text.trim(), again );
      roundTrips++;
    }
    assertTrue( "nothing decoded", roundTrips > 0 );
  }

  /** The layout: envelope version, then for keys the payload, for activations their own version then the payload. */
  @Test
  public void payloadVersionsAreWhereTheyWere() throws Exception {
    for ( String file : goldenFiles() ) {
      if ( !file.matches( "v\\d-.*\\.(txt|helixact)" ) ) {
        continue;
      }
      String text = GoldenLicenses.text( file ).trim();
      boolean activation = text.startsWith( Activation.PREFIX );
      byte[] raw = Base64.getUrlDecoder().decode( text.substring( ( activation ? Activation.PREFIX
        : LicenseKey.PREFIX ).length() ) );
      assertEquals( file + ": envelope version", 1, raw[ 0 ] );
      int payloadVersion = activation ? raw[ 6 ] : raw[ 3 ];
      if ( activation ) {
        assertEquals( file + ": activation version", 1, raw[ 3 ] );
      }
      assertEquals( file + ": payload version", file.charAt( 1 ) - '0', payloadVersion );
    }
  }

  /** Names customers, scripts and other programs rely on. */
  @Test
  public void namesAndPlacesAreUnchanged() {
    assertEquals( "HELIX1-", LicenseKey.PREFIX );
    assertEquals( "HELIXACT-", Activation.PREFIX );
    assertEquals( "HELIXREQ-", ActivationRequest.PREFIX );
    assertEquals( "HELIXREL-", ReleaseCode.PREFIX );
    assertEquals( "SHA256withECDSA", Codec.SIGNATURE_ALGORITHM );
    assertEquals( "helix.license.key", LicenseEnforcement.LICENSE_KEY_SYSTEM_PROPERTY );
    assertEquals( "HELIX_LICENSE", LicenseEnforcement.LICENSE_KEY_ENV );
    assertEquals( "helix.license.file", LicenseStore.FILE_PROPERTY );
    assertEquals( "HELIX_LICENSE_FILE", LicenseStore.FILE_ENV );
    assertEquals( ".helix-license", LicenseStore.FILE_NAME );
    assertEquals( ".helixact", Activator.DROP_EXTENSION );
    assertEquals( 14, LicenseVerifier.GRACE_PERIOD_DAYS );
    assertEquals( 30, LicenseEnforcement.EXPIRY_WARNING_DAYS );
  }

  /** The fingerprint of a machine for a license: hashed the same way, so bound activations keep matching. */
  @Test
  public void machineFingerprintIsHashedAsBefore() throws Exception {
    MachineFingerprint golden = MachineFingerprint.of( GoldenLicenses.id( 1 ), GoldenLicenses.goldenMachine() );
    assertEquals( GoldenLicenses.lines( "golden-machine.fingerprint" ).get( 0 ), golden.encode() );
    assertArrayEquals( golden.encode().getBytes( StandardCharsets.US_ASCII ),
      MachineFingerprint.decode( golden.encode() ).encode().getBytes( StandardCharsets.US_ASCII ) );
  }

  /** The golden license files, as listed in SHA256SUMS. */
  static List<String> goldenFiles() throws Exception {
    List<String> files = new ArrayList<>();
    for ( String line : GoldenLicenses.lines( "SHA256SUMS" ) ) {
      String name = line.split( "  ", 2 )[ 1 ];
      if ( !name.endsWith( ".der" ) && !name.endsWith( ".fingerprint" ) ) {
        files.add( name );
      }
    }
    return files;
  }

  private static String sha256( byte[] bytes ) throws Exception {
    StringBuilder hex = new StringBuilder();
    for ( byte b : MessageDigest.getInstance( "SHA-256" ).digest( bytes ) ) {
      hex.append( String.format( "%02x", b ) );
    }
    return hex.toString();
  }
}
