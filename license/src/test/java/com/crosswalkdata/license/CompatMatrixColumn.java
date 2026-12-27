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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * TEST ONLY. One column of the compatibility matrix ({@code src/test/compat/run-matrix.sh}): run with one license
 * jar on the class path (not this module's classes), it reads every golden file listed in {@code expected.tsv} with
 * that jar and prints, per row, a short outcome and the full one. Not run by the build.
 */
public final class CompatMatrixColumn {

  private static final Pattern VERSION = Pattern.compile( "Unsupported license payload version: (\\d+)" );

  private CompatMatrixColumn() {
  }

  public static void main( String[] args ) throws Exception {
    PublicKey key = GoldenLicenses.testPublicKey();
    for ( String[] row : GoldenLicenses.expectations() ) {
      String full = GoldenObservation.observe( row[ 0 ], row[ 1 ], row[ 2 ], row[ 3 ], key );
      System.out.println( String.join( "\t", row[ 0 ], row[ 1 ], row[ 2 ], row[ 3 ], cell( full ), full ) );
    }
  }

  /** Per grant: allowed, in grace, or the reason it isn't (v4). */
  static String grantsCell( String full ) {
    StringBuilder cell = new StringBuilder();
    String[] parts = full.split( " \\| " );
    for ( int i = 1; i < parts.length; i++ ) {
      String[] grant = parts[ i ].split( "=", 2 );
      String reason = grant[ 1 ].split( " ", 2 )[ 0 ];
      cell.append( i > 1 ? ", " : "" ).append( grant[ 0 ] ).append( ' ' ).append( reason.equals( "ALLOWED" ) ? "ok"
        : reason.equals( "ALLOWED_IN_GRACE" ) ? "grace" : reason.toLowerCase( java.util.Locale.ROOT ).replace( '_', ' ' ) );
    }
    return cell.toString();
  }

  /** The outcome in a word or two, for the table. */
  static String cell( String full ) {
    String status = full.split( " \\| ", 2 )[ 0 ];
    if ( status.startsWith( "VALID grace-until=" ) ) {
      return "ok, grace to " + status.substring( "VALID grace-until=".length(), "VALID grace-until=".length() + 10 );
    }
    switch ( status ) {
      case "VALID":
        return "ok";
      case "NOT_ACTIVATED":
        return "key ok, not activated";
      case "EXPIRED":
        return "expired";
      case "WRONG_MACHINE":
        return "wrong machine";
      case "INVALID_SIGNATURE":
        return full.contains( "does not know (key id" ) ? "unknown key" : "bad signature";
      case "REQUEST":
      case "RELEASE":
        return "read";
      case "GRANTS":
        return grantsCell( full );
      case "MALFORMED":
        Matcher m = VERSION.matcher( full );
        return m.find() ? "refused: v" + m.group( 1 ) : "malformed";
      default:
        return status.toLowerCase( java.util.Locale.ROOT );
    }
  }
}
