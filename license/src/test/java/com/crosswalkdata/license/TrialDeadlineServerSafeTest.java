/*
 * Copyright (c) 2026 CrossWalk Data. All rights reserved.
 */
package com.crosswalkdata.license;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.UUID;
import org.junit.After;
import org.junit.Test;

/**
 * The timer that ends the process when a trial ends (TrialDeadline) belongs to the PDI desktop path only: in
 * server-safe mode, license checks never start it. The positive control shows the same checks start it in the default
 * mode, so the count is what the server-safe path is measured by.
 */
public class TrialDeadlineServerSafeTest {

  @After
  public void reset() {
    LicenseEnforcement.setServerSafe( false );
    System.clearProperty( LicenseFormatV4Test.SERVER_SAFE_PROPERTY_NAME );
    System.clearProperty( LicenseEnforcement.LICENSE_KEY_SYSTEM_PROPERTY );
  }

  /** A running trial (30 days from now), installed through the system property. */
  private static void installRunningTrial() throws Exception {
    long now = System.currentTimeMillis();
    LicensePayload trial = LicensePayload.trial( UUID.randomUUID(), "Acme", "ce", now - 1000, 0, InstanceLimit.NONE )
      .startTrial( now );
    System.setProperty( LicenseEnforcement.LICENSE_KEY_SYSTEM_PROPERTY,
      Activation.sign( trial, UUID.randomUUID(), now, null, TestKeys.devPrivateKey() ).encode() );
  }

  @Test
  public void serverSafeChecksNeverStartTheTrialTimer() throws Exception {
    installRunningTrial();
    LicenseEnforcement.setServerSafe( true );
    int before = TrialDeadline.calls();
    for ( int i = 0; i < 3; i++ ) {
      assertTrue( LicenseEnforcement.requireLicensed().getPayload().isTrial() );
      LicenseEnforcement.check();
    }
    assertEquals( "the server-safe path called TrialDeadline.enforce", before, TrialDeadline.calls() );
  }

  @Test
  public void theSystemPropertyAloneKeepsTheDefaultMode() throws Exception {
    installRunningTrial();
    System.setProperty( LicenseFormatV4Test.SERVER_SAFE_PROPERTY_NAME, "true" );
    int before = TrialDeadline.calls();
    assertTrue( LicenseEnforcement.requireLicensed().getPayload().isTrial() );
    assertEquals( before + 1, TrialDeadline.calls() );
  }

  @Test
  public void stateNeverStartsTheTimerInEitherMode() throws Exception {
    installRunningTrial();
    int before = TrialDeadline.calls();
    for ( boolean serverSafe : new boolean[] { false, true } ) {
      LicenseEnforcement.setServerSafe( serverSafe );
      LicenseState.Kind kind = LicenseEnforcement.state().getKind();
      assertTrue( kind.name(), kind == LicenseState.Kind.TRIAL || kind == LicenseState.Kind.ENDING );
      LicenseEnforcement.state( EntitlementId.HELIX_CORE );
    }
    assertEquals( "state() called TrialDeadline.enforce", before, TrialDeadline.calls() );
  }

  @Test
  public void theDefaultModeStartsIt() throws Exception {
    installRunningTrial();
    int before = TrialDeadline.calls();
    assertTrue( LicenseEnforcement.requireLicensed().getPayload().isTrial() );
    // the timer is set for the trial's end, 30 days away: it doesn't fire during the test
    assertEquals( before + 1, TrialDeadline.calls() );
  }
}
