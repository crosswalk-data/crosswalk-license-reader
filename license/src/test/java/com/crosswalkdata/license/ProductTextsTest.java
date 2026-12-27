/*
 * Copyright (c) 2026 CrossWalk Data. All rights reserved.
 */
package com.crosswalkdata.license;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.UUID;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * The messages name the product and its tools (CWBA-575): PDI's, word for word, by default; Helix's when it names
 * them, through system properties (its command line) or {@link ProductTexts#set} (its server).
 */
public class ProductTextsTest {

  private static final long DAY = 24L * 60 * 60 * 1000;
  private static final String[] PROPERTIES = { ProductTexts.PRODUCT_PROPERTY, ProductTexts.COMMAND_PROPERTY,
    ProductTexts.WINDOWS_COMMAND_PROPERTY, ProductTexts.ACTIVATION_WINDOW_PROPERTY, ProductTexts.AFTER_END_PROPERTY,
    LicenseStore.FILE_PROPERTY };

  @Rule
  public TemporaryFolder temp = new TemporaryFolder();
  private final String[] saved = new String[ PROPERTIES.length ];

  @Before
  public void isolate() {
    for ( int i = 0; i < PROPERTIES.length; i++ ) {
      saved[ i ] = System.getProperty( PROPERTIES[ i ] );
      System.clearProperty( PROPERTIES[ i ] );
    }
    ProductTexts.reset();
  }

  @After
  public void restore() {
    for ( int i = 0; i < PROPERTIES.length; i++ ) {
      if ( saved[ i ] == null ) {
        System.clearProperty( PROPERTIES[ i ] );
      } else {
        System.setProperty( PROPERTIES[ i ], saved[ i ] );
      }
    }
    ProductTexts.reset();
  }

  private static LicenseValidationResult expired() {
    return LicenseValidationResult.expired( new LicensePayload( UUID.randomUUID(), "Acme", "ee", 0, DAY ) );
  }

  private static LicenseValidationResult inGrace( long end ) throws Exception {
    LicensePayload payload = new LicensePayload( UUID.randomUUID(), "Acme", "ee", 0, end );
    return LicenseValidationResult.validInGrace( Activation.sign( payload, UUID.randomUUID(), 0, null,
      TestKeys.devPrivateKey() ), end + 14 * DAY );
  }

  private static void helix() {
    ProductTexts.set( "Helix", "helix-license.sh", null, "Administration > License in the console",
      "it is no longer licensed" );
  }

  private static void assertNoPdiTools( String text ) {
    assertFalse( text, text.contains( "PDI" ) );
    assertFalse( text, text.contains( "Spoon" ) );
    assertFalse( text, text.contains( "./license.sh" ) );
    assertFalse( text, text.contains( "License.bat" ) );
    assertFalse( text, text.contains( "won't start" ) );
  }

  // --- PDI's wording, unchanged ------------------------------------------------------------------------------------

  @Test
  public void byDefaultTheAdviceIsPdisWordForWord() {
    assertEquals( "Activate PDI: start Spoon and follow the activation window, or run './license.sh activate'"
      + " (License.bat activate on Windows).", LicenseEnforcement.advice( LicenseValidationResult.notInstalled( "x" ) ) );
    assertEquals( "Its 14-day grace period is over as well. Ask CrossWalk Data to renew the license, then install the"
      + " activation code that comes with the renewal: paste it in Spoon's activation window, run './license.sh"
      + " install <code or file>', or drop the .helixact file into the PDI folder.",
      LicenseEnforcement.advice( expired() ) );
  }

  @Test
  public void byDefaultTheWarningsArePdis() throws Exception {
    long end = 100 * DAY;
    String grace = LicenseEnforcement.expiryWarning( inGrace( end ), end + DAY ).get();
    assertTrue( grace, grace.startsWith( "This PDI license EXPIRED on " ) );
    assertTrue( grace, grace.contains( ". PDI keeps working for a grace period until " ) );
    assertTrue( grace, grace.contains( "; after that it won't start." ) );
    assertEquals( "PDI", ProductTexts.product() );
    assertEquals( "'./license.sh usage'", ProductTexts.run( "usage" ) );
  }

  // --- another product ---------------------------------------------------------------------------------------------

  @Test
  public void aCommandLineNamesItsProductAndCommandWithSystemProperties() {
    System.setProperty( ProductTexts.PRODUCT_PROPERTY, "Helix" );
    System.setProperty( ProductTexts.COMMAND_PROPERTY, "helix-license.sh" );
    String advice = LicenseEnforcement.advice( LicenseValidationResult.notInstalled( "x" ) );
    assertEquals( "Activate Helix: run 'helix-license.sh activate'.", advice );
    assertNoPdiTools( advice + LicenseEnforcement.advice( expired() ) );
  }

  @Test
  public void aServerNamesItsActivationPlace() throws Exception {
    helix();
    assertEquals( "Activate Helix: use Administration > License in the console, or run 'helix-license.sh activate'.",
      LicenseEnforcement.advice( LicenseValidationResult.notInstalled( "x" ) ) );
    String renew = LicenseEnforcement.advice( expired() );
    assertTrue( renew, renew.contains( "paste it in Administration > License in the console, run 'helix-license.sh"
      + " install <code or file>'" ) );
    long end = 100 * DAY;
    String grace = LicenseEnforcement.expiryWarning( inGrace( end ), end + DAY ).get();
    assertTrue( grace, grace.startsWith( "This Helix license EXPIRED on " ) );
    assertTrue( grace, grace.contains( "; after that it is no longer licensed." ) );
    String soon = LicenseEnforcement.expiryWarning( inGrace( end ), end - 10 * DAY ).orElse( "" );
    assertNoPdiTools( renew + grace + soon + LicenseValidationResult.untrustedKey( "k0" ).getMessage()
      + inGrace( end ).getMessage() );
  }

  @Test
  public void aDroppedActivationGoesBesideAConfiguredLicenseFile() {
    helix();
    File dir = temp.getRoot();
    System.setProperty( LicenseStore.FILE_PROPERTY, new File( dir, ".helix-license" ).getPath() );
    String renew = LicenseEnforcement.advice( expired() );
    assertTrue( renew, renew.endsWith( "drop the .helixact file into the license file's folder ("
      + dir.getAbsolutePath() + ")." ) );
  }

  @Test
  public void aWindowsCommandIsNamedOnlyWhenGiven() {
    ProductTexts.set( "Helix", "helix-license.sh", "helix-license.bat", null, "it is no longer licensed" );
    assertEquals( "Activate Helix: run 'helix-license.sh activate' (helix-license.bat activate on Windows).",
      LicenseEnforcement.advice( LicenseValidationResult.notInstalled( "x" ) ) );
  }

  @Test( expected = IllegalArgumentException.class )
  public void theProductIsNeeded() {
    ProductTexts.set( " ", "helix-license.sh", null, null, "it is no longer licensed" );
  }
}
