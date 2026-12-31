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

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The final v4 format (docs/licensing/license-format-v4.md): product families, a count and a unit per grant, the
 * signing key id and the trusted key list, and the v4 behaviour around grace, clock differences, read-only folders and
 * dropped upgrade files. Two key pairs are made at run time for the key list tests; no key is stored.
 */
public class LicenseFormatV4Test {

  private static final long DAY = 24L * 60 * 60 * 1000;
  private static final long START = 1_800_000_000_000L;
  private static final EntitlementId PLUGIN = EntitlementId.of( "plugin.example" );
  private static final EntitlementId REPORTING = EntitlementId.of( "helix.studio-reporting" );
  private static final EntitlementId PDI_EXTRA = EntitlementId.of( "pdi.extra" );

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
    System.clearProperty( SERVER_SAFE_PROPERTY_NAME );
    InstanceSlots.reset();
  }

  private static void set( String name, String value ) {
    if ( value == null ) {
      System.clearProperty( name );
    } else {
      System.setProperty( name, value );
    }
  }

  private static KeyPair newKeyPair() throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance( "EC" );
    generator.initialize( 256 );
    return generator.generateKeyPair();
  }

  private static LicensePayload v4( long end, EntitlementGrant... grants ) {
    return LicensePayload.withEntitlements( UUID.randomUUID(), "Acme", "ee", START, end, InstanceLimit.NONE, false,
      UUID.randomUUID(), 1, Arrays.asList( grants ) );
  }

  private static EntitlementGrant grant( EntitlementId id, long end ) {
    return new EntitlementGrant( id, START, end );
  }

  private static LicenseValidationResult activated( LicensePayload p, long now ) throws Exception {
    Activation a = Activation.sign( TestKeys.dev( p ), UUID.randomUUID(), START, null, TestKeys.devPrivateKey() );
    return new LicenseVerifier( TestKeys.devPublicKey(), id -> null, () -> now ).verify( Activation.decode( a.encode() ) );
  }

  // --- product families -------------------------------------------------------------------------------------------

  @Test
  public void aHelixLicenseWithoutPdiIsValid() throws Exception {
    LicensePayload helix = v4( 0, grant( EntitlementId.HELIX_CORE, 0 ), grant( REPORTING, 0 ), grant( PLUGIN, 0 ) );
    LicenseValidationResult r = activated( helix, START );
    assertTrue( r.isValid() );
    assertTrue( EntitlementDecision.evaluate( r, EntitlementId.HELIX_CORE, START ).isAllowed() );
    assertTrue( EntitlementDecision.evaluate( r, REPORTING, START ).isAllowed() );
    assertTrue( EntitlementDecision.evaluate( r, PLUGIN, START ).isAllowed() );
    assertEquals( EntitlementDecision.Reason.ENTITLEMENT_MISSING,
      EntitlementDecision.evaluate( r, EntitlementId.CORE, START ).getReason() );
    assertEquals( helix, LicensePayload.fromBytes( TestKeys.dev( helix ).toBytes() ).withKeyId( null ) );
  }

  @Test
  public void eachFamilyNeedsItsOwnCore() {
    List<List<EntitlementGrant>> refused = Arrays.asList(
      // helix.* without helix.core
      Arrays.asList( grant( EntitlementId.CORE, 0 ), grant( REPORTING, 0 ) ),
      // pdi.* without pdi.core
      Arrays.asList( grant( EntitlementId.HELIX_CORE, 0 ), grant( PDI_EXTRA, 0 ) ),
      // no core at all
      Collections.singletonList( grant( PLUGIN, 0 ) ),
      Collections.singletonList( grant( EntitlementId.of( "spark.executors" ), 0 ) ) );
    for ( List<EntitlementGrant> grants : refused ) {
      try {
        v4( 0, grants.toArray( new EntitlementGrant[ 0 ] ) );
        fail( "accepted " + grants );
      } catch ( IllegalArgumentException expected ) {
        // refused
      }
    }
    // plugin.* with either core, and both families in one license
    v4( 0, grant( EntitlementId.CORE, 0 ), grant( PLUGIN, 0 ) );
    v4( 0, grant( EntitlementId.HELIX_CORE, 0 ), grant( PLUGIN, 0 ) );
    v4( 0, grant( EntitlementId.CORE, 0 ), grant( EntitlementId.HELIX_CORE, 0 ), grant( PDI_EXTRA, 0 ),
      grant( REPORTING, 0 ), grant( EntitlementId.of( "spark.executors" ), 0 ) );
  }

  @Test
  public void aPluginRunsWhileEitherOfItsCoresRuns() throws Exception {
    // PDI core for the whole term, Helix core only for its first half
    long end = START + 100 * DAY;
    LicensePayload both = v4( end, grant( EntitlementId.CORE, end ), new EntitlementGrant( EntitlementId.HELIX_CORE,
      START, START + 50 * DAY ), grant( PLUGIN, 0 ), grant( REPORTING, 0 ) );
    LicenseValidationResult late = activated( both, START + 60 * DAY );
    assertTrue( EntitlementDecision.evaluate( late, PLUGIN, START + 60 * DAY ).isAllowed() );
    assertEquals( end, EntitlementDecision.evaluate( late, PLUGIN, START + 60 * DAY ).getEffectiveDeadline() );
    assertEquals( EntitlementDecision.Reason.CORE_INACTIVE,
      EntitlementDecision.evaluate( late, REPORTING, START + 60 * DAY ).getReason() );
  }

  @Test
  public void aCoreMustLieWithinTheLicenseTerm() {
    long end = START + 100 * DAY;
    for ( EntitlementGrant helix : Arrays.asList( new EntitlementGrant( EntitlementId.HELIX_CORE, START, end + 1 ),
      new EntitlementGrant( EntitlementId.HELIX_CORE, START, 0 ) ) ) {
      try {
        v4( end, grant( EntitlementId.CORE, end ), helix );
        fail( "accepted " + helix );
      } catch ( IllegalArgumentException expected ) {
        // refused
      }
    }
  }

  // --- count and unit -----------------------------------------------------------------------------------------------

  @Test
  public void everyGrantCarriesACountAndAUnit() throws Exception {
    LicensePayload p = TestKeys.dev( v4( 0, new EntitlementGrant( EntitlementId.HELIX_CORE, START, 0, 3, "workers" ),
      new EntitlementGrant( EntitlementId.of( "plugin.spark-executors" ), START, 0, 40, "executors" ),
      grant( PLUGIN, 0 ) ) );
    LicensePayload read = LicensePayload.fromBytes( p.toBytes() );
    assertEquals( p, read );
    EntitlementGrant helix = read.entitlement( EntitlementId.HELIX_CORE ).get();
    assertEquals( 3, helix.getCount() );
    assertEquals( "workers", helix.getUnit() );
    assertTrue( helix.isCounted() );
    EntitlementGrant unlimited = read.entitlement( PLUGIN ).get();
    assertEquals( 0, unlimited.getCount() );
    assertEquals( "", unlimited.getUnit() );
    // the count is signed: a changed count breaks the signature
    LicenseKey key = LicenseKey.sign( p, TestKeys.devPrivateKey() );
    byte[][] envelope = Codec.openEnvelope( (byte) 1, Codec.fromText( LicenseKey.PREFIX, true, key.encode(), "key" ), "key" );
    String text = new String( envelope[ 0 ], StandardCharsets.ISO_8859_1 );
    int at = text.indexOf( "workers" ) - 2;   // the count's low byte: 3
    assertEquals( 3, envelope[ 0 ][ at ] );
    envelope[ 0 ][ at ] = 9;
    String tampered = Codec.toText( LicenseKey.PREFIX, Codec.envelope( (byte) 1, envelope[ 0 ], envelope[ 1 ] ) );
    assertEquals( LicenseValidationResult.Status.INVALID_SIGNATURE,
      new LicenseVerifier( TestKeys.devPublicKey() ).verifyEntitlement( tampered ).getStatus() );
  }

  @Test
  public void aCountNeedsAUnitAndNoLimitHasNone() {
    for ( Object[] bad : new Object[][] { { 3, "" }, { 3, null }, { 0, "machines" }, { -1, "" }, { 2, "Machines" },
      { 2, "machines!" }, { 2, "a-unit-name-that-is-far-too-long-xx" } } ) {
      try {
        new EntitlementGrant( PLUGIN, START, 0, (Integer) bad[ 0 ], (String) bad[ 1 ] );
        fail( "accepted " + Arrays.toString( bad ) );
      } catch ( IllegalArgumentException expected ) {
        // refused
      }
    }
    assertEquals( new EntitlementGrant( PLUGIN, START, 0 ), new EntitlementGrant( PLUGIN, START, 0, 0, null ) );
    assertEquals( "machines", new EntitlementGrant( PLUGIN, START, 0, 10, "machines" ).withTerm( START, START + 1 )
      .getUnit() );
  }

  /** The layout of a grant, byte for byte (docs/licensing/license-format-v4.md). */
  @Test
  public void v4LayoutIsAsDocumented() throws Exception {
    UUID id = new UUID( 1, 2 );
    UUID org = new UUID( 3, 4 );
    LicensePayload p = LicensePayload.withEntitlements( id, "c", "ee", START, 0, InstanceLimit.NONE, false, org, 7,
      Arrays.asList( new EntitlementGrant( EntitlementId.HELIX_CORE, START, 0, 2, "workers" ) ) )
      .withKeyId( "k0123456789abcdef" );
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    DataOutputStream out = new DataOutputStream( buffer );
    out.writeByte( 4 );
    out.writeByte( 17 );
    out.writeBytes( "k0123456789abcdef" );
    out.writeLong( 1 );
    out.writeLong( 2 );
    out.writeShort( 1 );
    out.writeBytes( "c" );
    out.writeByte( 2 );
    out.writeBytes( "ee" );
    out.writeLong( START );
    out.writeLong( 0 );
    out.writeInt( 0 );
    out.writeByte( InstanceLimit.Counting.DECLARED.code );
    out.writeByte( 0 );
    out.writeByte( 0 );          // paid
    out.writeLong( 3 );
    out.writeLong( 4 );
    out.writeLong( 7 );          // revision
    out.writeShort( 1 );         // one grant
    out.writeByte( 10 );
    out.writeBytes( "helix.core" );
    out.writeLong( START );
    out.writeLong( 0 );
    out.writeInt( 2 );
    out.writeByte( 7 );
    out.writeBytes( "workers" );
    assertArrayEquals( buffer.toByteArray(), p.toBytes() );
    assertEquals( p, LicensePayload.fromBytes( buffer.toByteArray() ) );
  }

  // --- key ids and the trusted key list --------------------------------------------------------------------------

  @Test
  public void aV4LicenseIsCheckedWithTheKeyItNames() throws Exception {
    KeyPair first = newKeyPair();
    KeyPair second = newKeyPair();
    TrustedKeys both = TrustedKeys.of( first.getPublic(), second.getPublic() );
    LicensePayload p = v4( 0, grant( EntitlementId.CORE, 0 ), grant( PLUGIN, 0 ) );
    String byFirst = LicenseKey.sign( p.withKeyId( TrustedKeys.idOf( first.getPublic() ) ), first.getPrivate() ).encode();
    String bySecond = LicenseKey.sign( p.withKeyId( TrustedKeys.idOf( second.getPublic() ) ), second.getPrivate() )
      .encode();

    LicenseVerifier trustsBoth = new LicenseVerifier( first.getPublic(), both );
    assertTrue( trustsBoth.verifyEntitlement( byFirst ).isValid() );
    assertTrue( trustsBoth.verifyEntitlement( bySecond ).isValid() );

    LicenseVerifier trustsFirst = new LicenseVerifier( first.getPublic(), TrustedKeys.of( first.getPublic() ) );
    assertTrue( trustsFirst.verifyEntitlement( byFirst ).isValid() );
    LicenseValidationResult unknown = trustsFirst.verifyEntitlement( bySecond );
    assertEquals( LicenseValidationResult.Status.INVALID_SIGNATURE, unknown.getStatus() );
    assertTrue( unknown.getMessage(), unknown.getMessage().contains( TrustedKeys.idOf( second.getPublic() ) ) );

    // naming one trusted key while signed by the other is a bad signature
    String misnamed = LicenseKey.sign( p.withKeyId( TrustedKeys.idOf( first.getPublic() ) ), second.getPrivate() )
      .encode();
    assertEquals( LicenseValidationResult.Status.INVALID_SIGNATURE, trustsBoth.verifyEntitlement( misnamed ).getStatus() );
    assertEquals( "License signature does not match — it was not issued by CrossWalk Data, or has been altered",
      trustsBoth.verifyEntitlement( misnamed ).getMessage() );
  }

  /** v1 to v3 name no key: only the legacy key checks them, never another trusted key. */
  @Test
  public void olderFormatsAreCheckedOnlyWithTheLegacyKey() throws Exception {
    KeyPair legacy = newKeyPair();
    KeyPair other = newKeyPair();
    LicenseVerifier verifier = new LicenseVerifier( legacy.getPublic(), TrustedKeys.of( legacy.getPublic(),
      other.getPublic() ) );
    for ( LicensePayload old : Arrays.asList( new LicensePayload( UUID.randomUUID(), "Acme", "ee", START, 0 ),
      new LicensePayload( UUID.randomUUID(), "Acme", "ee", START, 0, InstanceLimit.of( 2,
        InstanceLimit.Counting.FOLDER, false ) ),
      LicensePayload.trial( UUID.randomUUID(), "Acme", "ee", START, 0, InstanceLimit.NONE ) ) ) {
      assertNull( old.getKeyId() );
      assertTrue( verifier.verifyEntitlement( LicenseKey.sign( old, legacy.getPrivate() ).encode() ).isValid() );
      assertEquals( LicenseValidationResult.Status.INVALID_SIGNATURE,
        verifier.verifyEntitlement( LicenseKey.sign( old, other.getPrivate() ).encode() ).getStatus() );
    }
  }

  @Test
  public void keyIdsComeFromTheKeysAndTheIssuerFindsItsOwn() throws Exception {
    KeyPair first = newKeyPair();
    KeyPair second = newKeyPair();
    String id = TrustedKeys.idOf( first.getPublic() );
    assertTrue( id, TrustedKeys.isKeyId( id ) );
    assertEquals( TrustedKeys.KEY_ID_LENGTH, id.length() );
    TrustedKeys both = TrustedKeys.of( first.getPublic(), second.getPublic() );
    assertEquals( Arrays.asList( id, TrustedKeys.idOf( second.getPublic() ) ), both.ids() );
    assertEquals( TrustedKeys.idOf( second.getPublic() ), both.idOf( second.getPrivate() ).get() );
    assertFalse( TrustedKeys.of( first.getPublic() ).idOf( second.getPrivate() ).isPresent() );
    // the built-in list holds exactly the key licenses are checked with today
    assertEquals( Collections.singletonList( TestKeys.devKeyId() ), LicenseVerifier.builtInTrustedKeys().ids() );
    assertEquals( Collections.singletonList( TestKeys.devKeyId() ), new LicenseVerifier().getTrustedKeys().ids() );
  }

  @Test
  public void aV4LicenseMustNameItsKey() throws Exception {
    LicensePayload unnamed = v4( 0, grant( EntitlementId.CORE, 0 ) );
    try {
      LicenseKey.sign( unnamed, TestKeys.devPrivateKey() );
      fail( "signed without a key id" );
    } catch ( LicenseException expected ) {
      // refused
    }
    try {
      Activation.sign( unnamed, UUID.randomUUID(), START, null, TestKeys.devPrivateKey() );
      fail( "signed without a key id" );
    } catch ( LicenseException expected ) {
      // refused
    }
    byte[] bytes = unnamed.toBytes();   // key id length 0
    assertEquals( 0, bytes[ 1 ] );
    try {
      LicensePayload.fromBytes( bytes );
      fail( "read a v4 payload without a key id" );
    } catch ( LicenseException expected ) {
      // refused
    }
    try {
      new LicensePayload( UUID.randomUUID(), "Acme", "ee", START, 0 ).withKeyId( TestKeys.devKeyId() );
      fail( "named a key in a v1 payload" );
    } catch ( IllegalStateException expected ) {
      // only v4 names keys
    }
    assertTrue( unnamed.sameContent( TestKeys.dev( unnamed ) ) );
    assertFalse( unnamed.equals( TestKeys.dev( unnamed ) ) );
  }

  // --- issue time and the issuer's clock -------------------------------------------------------------------------

  @Test
  public void anIssueTimeUpToTenMinutesAheadIsAccepted() throws Exception {
    LicensePayload p = v4( 0, grant( EntitlementId.CORE, 0 ), grant( PLUGIN, 0 ) );
    long fiveMinutesBefore = START - 5 * 60 * 1000;
    LicenseValidationResult r = activated( p, fiveMinutesBefore );
    assertTrue( r.getMessage(), r.isValid() );
    assertTrue( EntitlementDecision.evaluate( r, PLUGIN, fiveMinutesBefore ).isAllowed() );
    assertTrue( EntitlementDecision.evaluate( r, EntitlementId.CORE, fiveMinutesBefore ).isAllowed() );
    assertEquals( 10L * 60 * 1000, LicenseVerifier.ISSUE_CLOCK_TOLERANCE_MILLIS );
    long elevenMinutesBefore = START - 11 * 60 * 1000;
    assertEquals( LicenseValidationResult.Status.MALFORMED, activated( p, elevenMinutesBefore ).getStatus() );
  }

  // --- grace --------------------------------------------------------------------------------------------------------

  @Test
  public void grantsAnswerActiveInGraceDuringTheGraceDays() throws Exception {
    long end = START + 100 * DAY;
    LicensePayload p = v4( end, grant( EntitlementId.CORE, end ), grant( PLUGIN, 0 ),
      grant( EntitlementId.of( "plugin.short" ), START + 50 * DAY ) );
    long inGrace = end + 3 * DAY;
    LicenseValidationResult r = activated( p, inGrace );
    assertTrue( r.isInGracePeriod() );
    for ( EntitlementId id : Arrays.asList( EntitlementId.CORE, PLUGIN ) ) {
      EntitlementDecision d = EntitlementDecision.evaluate( r, id, inGrace );
      assertEquals( id.toString(), EntitlementDecision.Reason.ALLOWED_IN_GRACE, d.getReason() );
      assertTrue( d.isAllowed() );
      assertTrue( d.isInGracePeriod() );
      assertEquals( end + 14 * DAY, d.getEffectiveDeadline() );
    }
    // a grant that ended before the license did is not carried by the license's grace
    assertEquals( EntitlementDecision.Reason.ENTITLEMENT_EXPIRED,
      EntitlementDecision.evaluate( r, EntitlementId.of( "plugin.short" ), inGrace ).getReason() );
    // after the grace period the activation itself is refused
    assertFalse( activated( p, end + 14 * DAY ).isValid() );
  }

  @Test
  public void aTrialHasNoGrace() throws Exception {
    LicensePayload pending = LicensePayload.withEntitlements( UUID.randomUUID(), "Trial", "ce", START, 0,
      InstanceLimit.NONE, true, UUID.randomUUID(), 1, Arrays.asList( grant( EntitlementId.HELIX_CORE, 0 ),
        grant( PLUGIN, 0 ) ) );
    LicensePayload started = pending.startTrial( START );
    assertFalse( activated( started, started.getExpiresAt() ).isValid() );
    assertTrue( EntitlementDecision.evaluate( activated( started, START + DAY ), PLUGIN, START + DAY ).isAllowed() );
  }

  // --- read-only folders --------------------------------------------------------------------------------------------

  @Test
  public void v4WorksWithoutAWritableFolder() throws Exception {
    Path folder = temp.newFolder( "mounted" ).toPath();
    Path license = folder.resolve( "license" );
    long now = System.currentTimeMillis();
    LicensePayload p = LicensePayload.withEntitlements( UUID.randomUUID(), "Acme", "ee", now - DAY, now + 100 * DAY,
      InstanceLimit.NONE, false, UUID.randomUUID(), 1, Arrays.asList(
        new EntitlementGrant( EntitlementId.CORE, now - DAY, now + 100 * DAY ), new EntitlementGrant( PLUGIN, now - DAY, 0 ) ) );
    Files.write( license, Activation.sign( TestKeys.dev( p ), UUID.randomUUID(), now - DAY, null,
      TestKeys.devPrivateKey() ).encode().getBytes( StandardCharsets.US_ASCII ) );
    Files.setPosixFilePermissions( folder, PosixFilePermissions.fromString( "r-xr-xr-x" ) );
    try {
      System.setProperty( LicenseStore.FILE_PROPERTY, license.toString() );
      LicenseValidationResult r = LicenseEnforcement.check( new LicenseVerifier(), now );
      assertTrue( r.getMessage(), r.isValid() );
      assertTrue( EntitlementDecision.evaluate( r, PLUGIN, now ).isAllowed() );
      try ( java.util.stream.Stream<Path> files = Files.list( folder ) ) {
        assertEquals( 1, files.count() );   // nothing written
      }
    } finally {
      Files.setPosixFilePermissions( folder, PosixFilePermissions.fromString( "rwx------" ) );
    }
  }

  @Test
  public void aReadOnlyFolderStillRefusesAnOlderRevisionItRecorded() throws Exception {
    Path folder = temp.newFolder( "mounted" ).toPath();
    Path license = folder.resolve( "license" );
    System.setProperty( LicenseStore.FILE_PROPERTY, license.toString() );
    long now = System.currentTimeMillis();
    UUID id = UUID.randomUUID();
    UUID org = UUID.randomUUID();
    LicenseValidationResult second = activatedRevision( id, org, 2, now );
    EntitlementRevisions.accept( second );   // recorded while writable
    Files.setPosixFilePermissions( folder, PosixFilePermissions.fromString( "r-xr-xr-x" ) );
    try {
      EntitlementRevisions.accept( second );
      try {
        EntitlementRevisions.accept( activatedRevision( id, org, 1, now ) );
        fail( "older revision accepted" );
      } catch ( LicenseException expected ) {
        // refused
      }
    } finally {
      Files.setPosixFilePermissions( folder, PosixFilePermissions.fromString( "rwx------" ) );
    }
  }

  private static LicenseValidationResult activatedRevision( UUID id, UUID org, long revision, long now )
    throws Exception {
    LicensePayload p = LicensePayload.withEntitlements( id, "Acme", "ee", now - DAY, 0, InstanceLimit.NONE, false, org,
      revision, Arrays.asList( new EntitlementGrant( EntitlementId.CORE, now - DAY, 0 ) ) );
    return new LicenseVerifier().verify( Activation.sign( TestKeys.dev( p ), UUID.randomUUID(), now, null,
      TestKeys.devPrivateKey() ) );
  }

  // --- dropped upgrade files --------------------------------------------------------------------------------------

  @Test
  public void aDroppedUpgradeToV4IsInstalled() throws Exception {
    long now = System.currentTimeMillis();
    UUID licenseId = UUID.randomUUID();
    UUID activationId = UUID.randomUUID();
    LicensePayload v1 = new LicensePayload( licenseId, "Acme", "ee", now - DAY, now + 100 * DAY );
    LicenseStore.write( Activation.sign( v1, activationId, now - DAY, null, TestKeys.devPrivateKey() ).encode() );
    LicensePayload upgraded = LicensePayload.withEntitlements( licenseId, "Acme", "ee", now - DAY, now + 100 * DAY,
      InstanceLimit.NONE, false, UUID.randomUUID(), 1, Arrays.asList(
        new EntitlementGrant( EntitlementId.CORE, now - DAY, now + 100 * DAY ), new EntitlementGrant( PLUGIN, now - DAY, 0 ) ) );
    String upgrade = Activation.sign( TestKeys.dev( upgraded ), activationId, now, null, TestKeys.devPrivateKey() )
      .encode();
    Path dropped = java.nio.file.Paths.get( LicenseStore.kettleDirectory() ).resolve( "upgrade.helixact" );
    Files.write( dropped, upgrade.getBytes( StandardCharsets.US_ASCII ) );

    LicenseValidationResult r = LicenseEnforcement.check();
    assertTrue( r.getMessage(), r.isValid() );
    assertTrue( r.getPayload().hasEntitlements() );
    assertEquals( upgrade, LicenseStore.read().get() );
    assertFalse( Files.exists( dropped ) );
    assertTrue( Files.exists( dropped.resolveSibling( "upgrade.helixact.installed" ) ) );
    assertTrue( LicenseEnforcement.inspectEntitlement( PLUGIN ).isAllowed() );

    // and the v1 license can't come back by being dropped again
    Path again = dropped.resolveSibling( "old.helixact" );
    Files.write( again, Activation.sign( v1, activationId, now - DAY, null, TestKeys.devPrivateKey() ).encode()
      .getBytes( StandardCharsets.US_ASCII ) );
    assertTrue( LicenseEnforcement.check().getPayload().hasEntitlements() );
    assertTrue( Files.exists( again ) );
  }

  @Test
  public void anUpgradeOfAnotherLicenseOrShorterTermIsNotInstalled() throws Exception {
    long now = System.currentTimeMillis();
    LicensePayload v1 = new LicensePayload( UUID.randomUUID(), "Acme", "ee", now - DAY, now + 100 * DAY );
    LicenseValidationResult current = new LicenseVerifier().verify( Activation.sign( v1, UUID.randomUUID(), now, null,
      TestKeys.devPrivateKey() ) );
    for ( LicensePayload candidate : Arrays.asList(
      upgradeOf( UUID.randomUUID(), now - DAY, now + 100 * DAY ),
      upgradeOf( v1.getLicenseId(), now - DAY, now + 50 * DAY ),
      upgradeOf( v1.getLicenseId(), now - 2 * DAY, now + 100 * DAY ) ) ) {
      LicenseValidationResult next = new LicenseVerifier().verify( Activation.sign( TestKeys.dev( candidate ),
        UUID.randomUUID(), now, null, TestKeys.devPrivateKey() ) );
      assertTrue( next.isValid() );
      assertFalse( Activator.renews( next, current ) );
      assertFalse( Activator.renews( current, next ) );
    }
    LicenseValidationResult same = new LicenseVerifier().verify( Activation.sign( TestKeys.dev( upgradeOf(
      v1.getLicenseId(), now - DAY, now + 100 * DAY ) ), UUID.randomUUID(), now, null, TestKeys.devPrivateKey() ) );
    assertTrue( Activator.renews( same, current ) );
    assertFalse( Activator.renews( current, same ) );
  }

  private static LicensePayload upgradeOf( UUID licenseId, long issued, long end ) {
    return LicensePayload.withEntitlements( licenseId, "Acme", "ee", issued, end, InstanceLimit.NONE, false,
      UUID.randomUUID(), 1, Arrays.asList( new EntitlementGrant( EntitlementId.CORE, issued, end ) ) );
  }

  // --- server-safe mode ------------------------------------------------------------------------------------------

  /** The system property earlier versions read; it no longer turns server-safe mode on. */
  static final String SERVER_SAFE_PROPERTY_NAME = "helix.license.server-safe";

  @Test
  public void serverSafeModeIsOffByDefaultAndSetByTheServer() {
    assertFalse( LicenseEnforcement.isServerSafe() );
    System.setProperty( SERVER_SAFE_PROPERTY_NAME, "true" );
    assertFalse( LicenseEnforcement.isServerSafe() );
    System.clearProperty( SERVER_SAFE_PROPERTY_NAME );
    LicenseEnforcement.setServerSafe( true );
    assertTrue( LicenseEnforcement.isServerSafe() );
  }

  /** A license counted in a folder: with only the system property set, the check works as in the default mode. */
  @Test
  public void theSystemPropertyAloneKeepsTheDefaultMode() throws Exception {
    System.setProperty( InstanceSlots.FOLDER_PROPERTY, temp.newFolder( "slots-property" ).getAbsolutePath() );
    try {
      LicensePayload counted = new LicensePayload( UUID.randomUUID(), "Acme", "ee", 0, 0,
        InstanceLimit.of( 2, InstanceLimit.Counting.FOLDER, false ) );
      LicenseStore.write( Activation.sign( counted, UUID.randomUUID(), 0, null, TestKeys.devPrivateKey() ).encode() );
      System.setProperty( SERVER_SAFE_PROPERTY_NAME, "true" );
      assertTrue( LicenseEnforcement.requireLicensed().isValid() );
      assertTrue( InstanceSlots.current().isPresent() );
    } finally {
      System.clearProperty( SERVER_SAFE_PROPERTY_NAME );
      System.clearProperty( InstanceSlots.FOLDER_PROPERTY );
      InstanceSlots.reset();
    }
  }

  /** A license counted in a folder: server-safe mode checks it but takes no process slot. */
  @Test
  public void serverSafeModeTakesNoProcessSlot() throws Exception {
    LicensePayload counted = new LicensePayload( UUID.randomUUID(), "Acme", "ee", 0, 0,
      InstanceLimit.of( 2, InstanceLimit.Counting.FOLDER, false ) );
    LicenseStore.write( Activation.sign( counted, UUID.randomUUID(), 0, null, TestKeys.devPrivateKey() ).encode() );
    // default mode: an unbound activation counted in a folder needs the folder named
    try {
      LicenseEnforcement.requireLicensed();
      fail( "expected a LicenseException" );
    } catch ( LicenseException e ) {
      assertTrue( e.getMessage(), e.getMessage().contains( InstanceSlots.FOLDER_ENV ) );
    }
    LicenseEnforcement.setServerSafe( true );
    assertTrue( LicenseEnforcement.requireLicensed().isValid() );
    assertFalse( InstanceSlots.current().isPresent() );
    LicenseEnforcement.requireEntitlement( EntitlementId.CORE );
    assertFalse( InstanceSlots.current().isPresent() );
    // an invalid license is still refused
    LicenseStore.write( "HELIXACT-garbage" );
    try {
      LicenseEnforcement.requireLicensed();
      fail( "expected a LicenseException" );
    } catch ( LicenseException expected ) {
      // refused
    }
  }

  /** A trial checked in server-safe mode: the process does not end at the trial's end. */
  @Test
  public void serverSafeModeDoesNotEndTheProcessAtATrialsEnd() throws Exception {
    for ( boolean serverSafe : new boolean[] { true, false } ) {
      Path home = temp.newFolder( "probe-home-" + serverSafe ).toPath();
      Path license = home.resolve( "license" );
      long now = System.currentTimeMillis();
      // a trial that ends 6 seconds from now; the probe checks it at once, then waits 12 seconds
      LicensePayload trial = LicensePayload.trial( UUID.randomUUID(), "Trial", "ce", now - 40 * DAY, 0,
        InstanceLimit.NONE ).startTrial( now - LicensePayload.TRIAL_MILLIS + 6000 );
      Files.write( license, Activation.sign( trial, UUID.randomUUID(), now, null, TestKeys.devPrivateKey() ).encode()
        .getBytes( StandardCharsets.US_ASCII ) );
      Process process = new ProcessBuilder( System.getProperty( "java.home" ) + "/bin/java", "-Duser.home=" + home,
        "-DKETTLE_HOME=" + home, TestKeys.keyFileArg(), "-D" + LicenseStore.FILE_PROPERTY + "=" + license,
        "-cp", System.getProperty( "java.class.path" ), ServerSafeProbe.class.getName(), String.valueOf( serverSafe ) ).redirectErrorStream( true ).start();
      try {
        assertTrue( "probe did not stop", process.waitFor( 60, java.util.concurrent.TimeUnit.SECONDS ) );
        String output = new String( readAll( process.getInputStream() ), StandardCharsets.UTF_8 );
        assertTrue( output, output.contains( "licensed" ) );
        // server-safe: still running after the trial's end; default: ended by the trial timer, as before
        assertEquals( output, serverSafe ? 42 : 1, process.exitValue() );
      } finally {
        process.destroyForcibly();
      }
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

  /** Checks the installed trial (server-safe when the argument is true), then waits past its end: exit 42 when alive. */
  public static class ServerSafeProbe {
    public static void main( String[] args ) throws Exception {
      LicenseEnforcement.setServerSafe( Boolean.parseBoolean( args[ 0 ] ) );
      LicenseEnforcement.requireLicensed();
      System.out.println( "licensed" );
      Thread.sleep( 12000 );
      System.exit( 42 );
    }
  }
}
