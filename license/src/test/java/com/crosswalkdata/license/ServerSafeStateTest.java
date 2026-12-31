/*
 * Copyright (c) 2026 CrossWalk Data. All rights reserved.
 */
package com.crosswalkdata.license;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * CWDI-352: license checks a server can make. {@link LicenseEnforcement#state()} answers a state and never ends the
 * process, never takes a process slot and never throws; and PDI's own checks ({@link LicenseEnforcement#requireLicensed()}
 * in the default mode) behave exactly as before.
 */
public class ServerSafeStateTest {

  private static final long DAY = 24L * 60 * 60 * 1000;
  private static final long START = 1_800_000_000_000L;
  private static final EntitlementId PLUGIN = EntitlementId.of( "plugin.example" );

  @Rule
  public TemporaryFolder temp = new TemporaryFolder();
  private String previousFile;
  private String previousHome;

  @Before
  public void isolate() {
    previousFile = System.getProperty( LicenseStore.FILE_PROPERTY );
    previousHome = System.getProperty( "KETTLE_HOME" );
    System.setProperty( "KETTLE_HOME", temp.getRoot().getAbsolutePath() );
    System.clearProperty( LicenseStore.FILE_PROPERTY );
  }

  @After
  public void restore() {
    set( LicenseStore.FILE_PROPERTY, previousFile );
    set( "KETTLE_HOME", previousHome );
    LicenseEnforcement.setServerSafe( false );
    System.clearProperty( LicenseFormatV4Test.SERVER_SAFE_PROPERTY_NAME );
    InstanceSlots.reset();
  }

  private static void set( String name, String value ) {
    if ( value == null ) {
      System.clearProperty( name );
    } else {
      System.setProperty( name, value );
    }
  }

  private static void install( LicensePayload payload ) throws Exception {
    LicensePayload signed = payload.hasEntitlements() ? TestKeys.dev( payload ) : payload;
    LicenseStore.write( Activation.sign( signed, UUID.randomUUID(), START, null, TestKeys.devPrivateKey() ).encode() );
  }

  private static LicenseState stateAt( long now, EntitlementId required ) throws Exception {
    return LicenseEnforcement.state( new LicenseVerifier( TestKeys.devPublicKey(), id -> null, () -> now ), required,
      now );
  }

  private static LicensePayload paid( long end ) {
    return new LicensePayload( UUID.randomUUID(), "Acme", "ee", START, end );
  }

  private static LicensePayload v4( long end, EntitlementGrant... grants ) {
    return LicensePayload.withEntitlements( UUID.randomUUID(), "Acme", "ee", START, end, InstanceLimit.NONE, false,
      UUID.randomUUID(), 1, Arrays.asList( grants ) );
  }

  // --- the states ------------------------------------------------------------------------------------------------

  @Test
  public void nothingInstalledIsNotLicensedAndDoesNotThrow() throws Exception {
    LicenseState state = stateAt( START, null );
    assertEquals( LicenseState.Kind.NOT_LICENSED, state.getKind() );
    assertFalse( state.isUsable() );
    assertFalse( state.getReason().isEmpty() );
    assertEquals( LicenseState.Kind.NOT_LICENSED, stateAt( START, PLUGIN ).getKind() );
  }

  @Test
  public void anUnreadableLicenseIsNotLicensedAndDoesNotThrow() throws Exception {
    LicenseStore.write( "HELIXACT-garbage" );
    assertEquals( LicenseState.Kind.NOT_LICENSED, stateAt( START, null ).getKind() );
    assertEquals( LicenseState.Kind.NOT_LICENSED, LicenseEnforcement.state().getKind() );
  }

  @Test
  public void aPaidLicenseIsLicensedThenEndingThenEnded() throws Exception {
    long end = START + 365 * DAY;
    install( paid( end ) );
    LicenseState licensed = stateAt( START + DAY, null );
    assertEquals( LicenseState.Kind.LICENSED, licensed.getKind() );
    assertEquals( end, licensed.getEndsAt() );
    assertEquals( "", licensed.getReason() );

    LicenseState soon = stateAt( end - 10 * DAY, null );
    assertEquals( LicenseState.Kind.ENDING, soon.getKind() );
    assertTrue( soon.isUsable() );
    assertTrue( soon.getReason(), soon.getReason().contains( "expires" ) );

    LicenseState grace = stateAt( end + 2 * DAY, null );
    assertEquals( LicenseState.Kind.ENDING, grace.getKind() );
    assertEquals( LicenseVerifier.graceEnds( paid( end ) ), grace.getEndsAt() );

    LicenseState ended = stateAt( end + ( LicenseVerifier.GRACE_PERIOD_DAYS + 1 ) * DAY, null );
    assertEquals( LicenseState.Kind.ENDED, ended.getKind() );
    assertFalse( ended.isUsable() );
  }

  @Test
  public void aPerpetualLicenseNeverEnds() throws Exception {
    install( paid( 0 ) );
    LicenseState state = stateAt( START + 3000 * DAY, null );
    assertEquals( LicenseState.Kind.LICENSED, state.getKind() );
    assertEquals( 0, state.getEndsAt() );
  }

  @Test
  public void aTrialIsTrialThenEnded() throws Exception {
    LicensePayload trial = LicensePayload.trial( UUID.randomUUID(), "Trial", "ce", START, 0, InstanceLimit.NONE )
      .startTrial( START );
    install( trial );
    LicenseState running = stateAt( START + DAY, null );
    assertEquals( LicenseState.Kind.TRIAL, running.getKind() );
    assertEquals( START + LicensePayload.TRIAL_MILLIS, running.getEndsAt() );
    assertEquals( LicenseState.Kind.TRIAL, stateAt( START + 2 * DAY, EntitlementId.CORE ).getKind() );
    // no grace period for a trial
    assertEquals( LicenseState.Kind.ENDED, stateAt( START + LicensePayload.TRIAL_MILLIS + DAY, null ).getKind() );
  }

  @Test
  public void aGrantIsLicensedMissingOrEnded() throws Exception {
    long pluginEnd = START + 100 * DAY;
    install( v4( START + 365 * DAY, new EntitlementGrant( EntitlementId.HELIX_CORE, START, START + 365 * DAY ),
      new EntitlementGrant( PLUGIN, START, pluginEnd ) ) );
    LicenseState plugin = stateAt( START + DAY, PLUGIN );
    assertEquals( LicenseState.Kind.LICENSED, plugin.getKind() );
    assertEquals( PLUGIN, plugin.getEntitlement() );
    assertEquals( pluginEnd, plugin.getEndsAt() );
    assertEquals( LicenseState.Kind.LICENSED, stateAt( START + DAY, EntitlementId.HELIX_CORE ).getKind() );
    // a Helix license holds no PDI core
    assertEquals( LicenseState.Kind.NOT_LICENSED, stateAt( START + DAY, EntitlementId.CORE ).getKind() );
    assertEquals( LicenseState.Kind.NOT_LICENSED, stateAt( START + DAY, EntitlementId.of( "plugin.other" ) )
      .getKind() );

    LicenseState ending = stateAt( pluginEnd - 5 * DAY, PLUGIN );
    assertEquals( LicenseState.Kind.ENDING, ending.getKind() );
    assertTrue( ending.getReason(), ending.getReason().contains( "plugin.example" ) );
    assertEquals( LicenseState.Kind.ENDED, stateAt( pluginEnd + DAY, PLUGIN ).getKind() );
  }

  // --- no process slot, no process end -----------------------------------------------------------------------------

  /** A license counted in a folder: state() answers in either mode and takes no slot. */
  @Test
  public void stateTakesNoProcessSlot() throws Exception {
    install( new LicensePayload( UUID.randomUUID(), "Acme", "ee", 0, 0,
      InstanceLimit.of( 2, InstanceLimit.Counting.FOLDER, false ) ) );
    for ( boolean serverSafe : new boolean[] { false, true } ) {
      LicenseEnforcement.setServerSafe( serverSafe );
      assertEquals( LicenseState.Kind.LICENSED, LicenseEnforcement.state().getKind() );
      assertEquals( LicenseState.Kind.LICENSED, LicenseEnforcement.state( EntitlementId.CORE ).getKind() );
      assertFalse( InstanceSlots.current().isPresent() );
    }
  }

  /**
   * A trial ending 6 seconds after the check. In the default mode the PDI check ends the process at the trial's end,
   * as before; state(), and the PDI check in server-safe mode, don't; nor does the timer started by a PDI check
   * before the server switched to server-safe mode.
   */
  @Test
  public void aTrialsEndEndsTheProcessOnlyForThePdiCheck() throws Exception {
    Map<String, Integer> expected = new LinkedHashMap<>();
    expected.put( "pdi default", 1 );
    expected.put( "pdi server-safe", 42 );
    expected.put( "state default", 42 );
    expected.put( "state server-safe", 42 );
    expected.put( "pdi default, then server-safe", 42 );
    for ( Map.Entry<String, Integer> run : expected.entrySet() ) {
      String[] how = run.getKey().split( " ", 2 );
      boolean serverSafe = how[ 1 ].equals( "server-safe" );
      assertEquals( run.getKey(), run.getValue().intValue(), probe( how[ 0 ], serverSafe,
        how[ 1 ].endsWith( "then server-safe" ) ) );
    }
  }

  private int probe( String check, boolean serverSafe, boolean switchLater ) throws Exception {
    Path home = temp.newFolder().toPath();
    Path license = home.resolve( "license" );
    long now = System.currentTimeMillis();
    LicensePayload trial = LicensePayload.trial( UUID.randomUUID(), "Trial", "ce", now - 40 * DAY, 0,
      InstanceLimit.NONE ).startTrial( now - LicensePayload.TRIAL_MILLIS + 6000 );
    Files.write( license, Activation.sign( trial, UUID.randomUUID(), now, null, TestKeys.devPrivateKey() ).encode()
      .getBytes( StandardCharsets.US_ASCII ) );
    Process process = new ProcessBuilder( System.getProperty( "java.home" ) + "/bin/java", "-Duser.home=" + home,
      "-DKETTLE_HOME=" + home, TestKeys.keyFileArg(), "-D" + LicenseStore.FILE_PROPERTY + "=" + license,
      "-cp", System.getProperty( "java.class.path" ), Probe.class.getName(), check, String.valueOf( switchLater ),
      String.valueOf( serverSafe ) ).redirectErrorStream( true ).start();
    try {
      assertTrue( "probe did not stop", process.waitFor( 60, TimeUnit.SECONDS ) );
      String output = new String( readAll( process.getInputStream() ), StandardCharsets.UTF_8 );
      assertTrue( output, output.contains( "checked" ) );
      return process.exitValue();
    } finally {
      process.destroyForcibly();
    }
  }

  private static byte[] readAll( java.io.InputStream in ) throws java.io.IOException {
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    byte[] chunk = new byte[ 4096 ];
    int n;
    while ( ( n = in.read( chunk ) ) != -1 ) {
      buffer.write( chunk, 0, n );
    }
    return buffer.toByteArray();
  }

  /** Checks the installed trial one way, then waits past its end: exit 42 when still alive. */
  public static class Probe {
    public static void main( String[] args ) throws Exception {
      LicenseEnforcement.setServerSafe( Boolean.parseBoolean( args[ 2 ] ) );
      if ( args[ 0 ].equals( "pdi" ) ) {
        LicenseEnforcement.requireLicensed();
      } else if ( !LicenseEnforcement.state().isUsable() ) {
        System.exit( 3 );
      }
      if ( Boolean.parseBoolean( args[ 1 ] ) ) {
        LicenseEnforcement.setServerSafe( true );
      }
      System.out.println( "checked" );
      Thread.sleep( 12000 );
      System.exit( 42 );
    }
  }

  // --- PDI's own checks, unchanged ----------------------------------------------------------------------------------

  /** requireLicensed() and requireEntitlement() in the default mode, for each kind of license, as before. */
  @Test
  public void pdiChecksBehaveAsBefore() throws Exception {
    // license, then: requireLicensed default / server-safe, slot taken by the default check
    assertPdi( null, "refused", "refused", false );
    assertPdi( paid( 0 ), "ok", "ok", false );
    assertPdi( new LicensePayload( UUID.randomUUID(), "Acme", "ee", 0, DAY ), "refused", "refused", false ); // ended
    assertPdi( new LicensePayload( UUID.randomUUID(), "Acme", "ee", 0, 0,
      InstanceLimit.of( 2, InstanceLimit.Counting.FOLDER, false ) ), "refused", "ok", false ); // folder must be named
    assertPdi( new LicensePayload( UUID.randomUUID(), "Acme", "ee", 0, 0,
      InstanceLimit.of( 2, InstanceLimit.Counting.SERVER, false ) ), "refused", "ok", false ); // needs a newer PDI
    // counted in a named folder: the PDI check takes a slot, the server-safe one doesn't
    System.setProperty( InstanceSlots.FOLDER_PROPERTY, temp.newFolder().getAbsolutePath() );
    try {
      assertPdi( new LicensePayload( UUID.randomUUID(), "Acme", "ee", 0, 0,
        InstanceLimit.of( 2, InstanceLimit.Counting.FOLDER, false ) ), "ok", "ok", true );
    } finally {
      System.clearProperty( InstanceSlots.FOLDER_PROPERTY );
    }
  }

  private void assertPdi( LicensePayload payload, String byDefault, String serverSafe, boolean slot )
    throws Exception {
    Path home = temp.newFolder().toPath();
    System.setProperty( "KETTLE_HOME", home.toString() );
    if ( payload != null ) {
      install( payload );
    }
    String label = payload == null ? "none" : payload.toString();
    LicenseEnforcement.setServerSafe( false );
    assertEquals( label + " default", byDefault, outcome() );
    assertEquals( label + " slot", slot, InstanceSlots.current().isPresent() );
    InstanceSlots.reset();
    LicenseEnforcement.setServerSafe( true );
    assertEquals( label + " server-safe", serverSafe, outcome() );
    assertFalse( label + " server-safe slot", InstanceSlots.current().isPresent() );
  }

  private static String outcome() {
    try {
      LicenseEnforcement.requireLicensed();
      LicenseEnforcement.requireEntitlement( EntitlementId.CORE );
      return "ok";
    } catch ( LicenseException e ) {
      return "refused";
    }
  }

  @Test
  public void stateNeverThrowsEvenWhenThePdiCheckDoes() {
    try {
      LicenseEnforcement.requireLicensed();
      fail( "nothing installed: expected a LicenseException" );
    } catch ( LicenseException expected ) {
      assertEquals( LicenseState.Kind.NOT_LICENSED, LicenseEnforcement.state().getKind() );
    }
  }
}
