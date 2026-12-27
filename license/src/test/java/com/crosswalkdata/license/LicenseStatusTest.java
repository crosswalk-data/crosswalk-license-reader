/*
 * Copyright (c) 2026 CrossWalk Data. All rights reserved.
 */
package com.crosswalkdata.license;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.Arrays;
import java.util.UUID;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** CWBA-574: {@link LicenseEnforcement#status()}, what a server's status page shows, from one read. */
public class LicenseStatusTest {

  private static final long DAY = 24L * 60 * 60 * 1000;
  private static final long START = 1_800_000_000_000L;
  private static final EntitlementId PLUGIN = EntitlementId.of( "plugin.example" );

  @Rule
  public TemporaryFolder temp = new TemporaryFolder();
  private String previousFile;
  private String previousHome;

  @Before
  public void isolate() throws Exception {
    previousFile = System.getProperty( LicenseStore.FILE_PROPERTY );
    previousHome = System.getProperty( "KETTLE_HOME" );
    System.setProperty( "KETTLE_HOME", temp.newFolder( "home" ).getAbsolutePath() );
    System.setProperty( LicenseStore.FILE_PROPERTY,
      new File( temp.newFolder( "helix-license" ), ".helix-license" ).getAbsolutePath() );
    System.clearProperty( LicenseEnforcement.LICENSE_KEY_SYSTEM_PROPERTY );
  }

  @After
  public void restore() {
    set( LicenseStore.FILE_PROPERTY, previousFile );
    set( "KETTLE_HOME", previousHome );
    System.clearProperty( LicenseEnforcement.LICENSE_KEY_SYSTEM_PROPERTY );
  }

  private static void set( String name, String value ) {
    if ( value == null ) {
      System.clearProperty( name );
    } else {
      System.setProperty( name, value );
    }
  }

  private static String activation( LicensePayload payload ) throws Exception {
    LicensePayload signed = payload.hasEntitlements() ? TestKeys.dev( payload ) : payload;
    return Activation.sign( signed, UUID.randomUUID(), START, null, TestKeys.devPrivateKey() ).encode();
  }

  private static LicenseStatus statusAt( long now ) throws Exception {
    return LicenseEnforcement.status( new LicenseVerifier( TestKeys.devPublicKey(), id -> null, () -> now ), now );
  }

  private static LicensePayload v4( long end ) {
    return LicensePayload.withEntitlements( UUID.randomUUID(), "Acme", "ee", START, end, InstanceLimit.NONE, false,
      UUID.randomUUID(), 1, Arrays.asList( new EntitlementGrant( EntitlementId.HELIX_CORE, START, end ),
        new EntitlementGrant( PLUGIN, START, START + 100 * DAY, 10, "users" ) ) );
  }

  @Test
  public void nothingInstalled() throws Exception {
    LicenseStatus status = statusAt( START );
    assertEquals( LicenseState.Kind.NOT_LICENSED, status.getState().getKind() );
    assertEquals( LicenseStatus.Source.NONE, status.getSource() );
    assertEquals( LicenseValidationResult.Status.NOT_INSTALLED, status.getResult().get().getStatus() );
    assertFalse( status.getPayload().isPresent() );
    assertFalse( status.isClockSetBack() );
  }

  @Test
  public void aLicenseFileGivesTheStateAndTheContentFromOneRead() throws Exception {
    long end = START + 365 * DAY;
    LicenseStore.write( activation( v4( end ) ) );
    LicenseStatus status = statusAt( START + DAY );
    assertEquals( LicenseState.Kind.LICENSED, status.getState().getKind() );
    assertEquals( end, status.getState().getEndsAt() );
    assertEquals( LicenseStatus.Source.FILE, status.getSource() );
    LicensePayload payload = status.getPayload().get();
    assertEquals( "Acme", payload.getCustomerId() );
    assertEquals( 2, payload.getEntitlements().size() );
    assertEquals( 10, payload.entitlement( PLUGIN ).get().getCount() );
    assertEquals( "users", payload.entitlement( PLUGIN ).get().getUnit() );
  }

  @Test
  public void anInlineLicenseComesFirst() throws Exception {
    LicenseStore.write( "HELIXACT-garbage" );
    System.setProperty( LicenseEnforcement.LICENSE_KEY_SYSTEM_PROPERTY, activation( v4( START + 365 * DAY ) ) );
    LicenseStatus status = statusAt( START + DAY );
    assertEquals( LicenseStatus.Source.INLINE, status.getSource() );
    assertTrue( status.getState().isUsable() );
  }

  @Test
  public void anUnreadableFileIsNotLicensedFromTheFile() throws Exception {
    LicenseStore.write( "HELIXACT-garbage" );
    LicenseStatus status = statusAt( START );
    assertEquals( LicenseState.Kind.NOT_LICENSED, status.getState().getKind() );
    assertEquals( LicenseStatus.Source.FILE, status.getSource() );
    assertFalse( status.getState().getReason().isEmpty() );
  }

  /** A clock set back: the state says not licensed, and the content is still there to show with a warning. */
  @Test
  public void aClockSetBackKeepsTheContent() throws Exception {
    long end = START + 365 * DAY;
    LicenseStore.write( activation( v4( end ) ) );
    assertTrue( statusAt( START + 30 * DAY ).getState().isUsable() );
    LicenseStatus back = statusAt( START + 2 * DAY );
    assertTrue( back.isClockSetBack() );
    assertEquals( LicenseState.Kind.NOT_LICENSED, back.getState().getKind() );
    assertEquals( "Acme", back.getPayload().get().getCustomerId() );
  }

  @Test
  public void theSideFilesStayBesideTheConfiguredFile() throws Exception {
    LicenseStore.write( activation( v4( START + 365 * DAY ) ) );
    statusAt( START + DAY );
    File dir = LicenseStore.getLicenseFilePath().toFile().getParentFile();
    assertTrue( new File( dir, ".helix-license.seen" ).exists() );
    assertFalse( new File( LicenseStore.kettleDirectory() ).exists() );
  }
}
