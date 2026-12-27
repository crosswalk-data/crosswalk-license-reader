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
import java.util.*;
import java.io.*;
import static org.junit.Assert.*;

public class EntitlementRuntimeTest {
  private static final long START = 1_700_000_000_000L;
  private static final EntitlementId PLUGIN = EntitlementId.of("plugin.example");
  private LicensePayload payload(long coreEnd, long pluginStart, long pluginEnd) throws Exception {
    return TestKeys.dev(LicensePayload.withEntitlements(UUID.randomUUID(), "Acme", "ee", START, coreEnd,
      InstanceLimit.NONE, false, UUID.randomUUID(), 1, Arrays.asList(
        new EntitlementGrant(PLUGIN, pluginStart, pluginEnd),
        new EntitlementGrant(EntitlementId.CORE, START, coreEnd))));
  }
  private LicenseValidationResult activated(LicensePayload p, long now) throws Exception {
    Activation a = Activation.sign(p, UUID.randomUUID(), START, null, TestKeys.devPrivateKey());
    return new LicenseVerifier(TestKeys.devPublicKey(), id -> null, () -> now).verify(Activation.decode(a.encode()));
  }
  private void rejects(byte[] bytes) throws Exception {
    try { LicensePayload.fromBytes(bytes); fail("malformed payload accepted"); }
    catch (LicenseException expected) { }
  }
  @Test public void exactIdAndWindowsAreStrict() {
    for (String id : Arrays.asList("PLUGIN.example", "plugin.*", "plugin", "plugin..x", "plugin.中国", "plugin.x ")) {
      try { EntitlementId.of(id); fail(id); } catch (IllegalArgumentException expected) { }
    }
    assertEquals(EntitlementId.CORE, EntitlementId.of("pdi.core"));
    EntitlementGrant g = new EntitlementGrant(PLUGIN, START, START+10);
    assertFalse(g.isActive(START-1)); assertTrue(g.isActive(START)); assertFalse(g.isActive(START+10));
  }
  @Test public void v4CanonicalRoundTripAndImmutableGrants() throws Exception {
    assertNotNull(payload(START+100, START, START+200).getKeyId());
    LicensePayload p = payload(START+100, START, START+200);
    assertEquals(4, p.toBytes()[0]); assertEquals(p, LicensePayload.fromBytes(p.toBytes()));
    assertEquals(EntitlementId.CORE, p.getEntitlements().get(0).getId());
    try { p.getEntitlements().clear(); fail(); } catch (UnsupportedOperationException expected) { }
  }
  @Test public void legacyBytesMatchOriginalLayout() throws Exception {
    UUID id = new UUID(1,2);
    for (int version=1; version<=3; version++) {
      InstanceLimit limit = version==2 ? InstanceLimit.of(2, InstanceLimit.Counting.DECLARED, false) : InstanceLimit.NONE;
      LicensePayload p = version==3 ? LicensePayload.trial(id,"c","ce",START,0,limit)
        : new LicensePayload(id,"c","ce",START,0,limit);
      ByteArrayOutputStream buffer = new ByteArrayOutputStream(); DataOutputStream out = new DataOutputStream(buffer);
      out.writeByte(version); out.writeLong(1); out.writeLong(2); out.writeShort(1); out.writeByte('c');
      out.writeByte(2); out.writeBytes("ce"); out.writeLong(START); out.writeLong(0);
      if(version>1) { out.writeInt(version==2?2:0); out.writeByte(0); out.writeByte(0); }
      assertArrayEquals(buffer.toByteArray(),p.toBytes());
      assertEquals(p, LicensePayload.fromBytes(p.toBytes()));
      assertFalse(p.hasEntitlements());
    }
  }
  @Test public void requiresExactPluginAndUnexpiredCore() throws Exception {
    LicensePayload p = payload(START+100,START,START+200);
    assertTrue(EntitlementDecision.evaluate(activated(p,START),PLUGIN,START).isAllowed());
    assertEquals(START+100,EntitlementDecision.evaluate(activated(p,START),PLUGIN,START).getEffectiveDeadline());
    assertEquals(EntitlementDecision.Reason.ENTITLEMENT_MISSING,
      EntitlementDecision.evaluate(activated(p,START),EntitlementId.of("plugin.other"),START).getReason());
    // in the license's grace period, a grant still running when the license ended is allowed, until the grace ends
    LicenseValidationResult grace = activated(p,START+100);
    assertTrue(grace.isValid());
    EntitlementDecision inGrace = EntitlementDecision.evaluate(grace,PLUGIN,START+100);
    assertEquals(EntitlementDecision.Reason.ALLOWED_IN_GRACE, inGrace.getReason());
    assertTrue(inGrace.isAllowed());
    assertEquals(LicenseVerifier.graceEnds(p), inGrace.getEffectiveDeadline());
  }
  @Test public void startEndAndRepeatedExecutionUseCurrentTime() throws Exception {
    LicensePayload p = payload(0,START+10,START+20);
    assertEquals(EntitlementDecision.Reason.ENTITLEMENT_NOT_YET_ACTIVE,
      EntitlementDecision.evaluate(activated(p,START),PLUGIN,START).getReason());
    assertTrue(EntitlementDecision.evaluate(activated(p,START+10),PLUGIN,START+10).isAllowed());
    assertEquals(EntitlementDecision.Reason.ENTITLEMENT_EXPIRED,
      EntitlementDecision.evaluate(activated(p,START+20),PLUGIN,START+20).getReason());
  }
  @Test public void unactivatedKeyOrLegacyCoreCannotGrantPlugin() throws Exception {
    LicensePayload p=payload(0,START,0);
    LicenseValidationResult key = new LicenseVerifier().verifyEntitlement(LicenseKey.sign(p,TestKeys.devPrivateKey()));
    assertEquals(EntitlementDecision.Reason.NOT_ACTIVATED,EntitlementDecision.evaluate(key,PLUGIN,START).getReason());
    LicensePayload old = new LicensePayload(UUID.randomUUID(),"Acme","ee",START,0);
    assertEquals(EntitlementDecision.Reason.ENTITLEMENT_MISSING,
      EntitlementDecision.evaluate(activated(old,START),PLUGIN,START).getReason());
    assertTrue(EntitlementDecision.evaluate(activated(old,START),EntitlementId.CORE,START).isAllowed());
  }
  @Test public void pendingAndStartedTrialsShareOneDeadline() throws Exception {
    LicensePayload p=TestKeys.dev(LicensePayload.withEntitlements(UUID.randomUUID(),"Trial","ce",START,0,
      InstanceLimit.NONE,true,UUID.randomUUID(),1,Arrays.asList(new EntitlementGrant(EntitlementId.CORE,START,0),
        new EntitlementGrant(PLUGIN,START,0))));
    assertFalse(EntitlementDecision.evaluate(activated(p,START),PLUGIN,START).isAllowed());
    LicensePayload started=p.startTrial(START+100);
    assertEquals(START+100+LicensePayload.TRIAL_MILLIS,started.getExpiresAt());
    assertEquals(started.getExpiresAt(),started.entitlement(PLUGIN).get().getExpiresAt());
    assertTrue(EntitlementDecision.evaluate(activated(started,START+100),PLUGIN,START+100).isAllowed());
    assertFalse(EntitlementDecision.evaluate(activated(started,started.getExpiresAt()),PLUGIN,started.getExpiresAt()).isAllowed());
    assertEquals(started,LicensePayload.fromBytes(started.toBytes()));
  }
  @Test public void alteredGrantBreaksSignature() throws Exception {
    LicensePayload p=payload(START+100,START,START+50);
    LicenseKey key=LicenseKey.sign(p,TestKeys.devPrivateKey());
    byte[][] envelope=Codec.openEnvelope((byte)1,Codec.fromText(LicenseKey.PREFIX,true,key.encode(),"license"),"license");
    // the last grant ends with its end time, count (4 bytes) and unit length (1): change the end time's last byte
    envelope[0][envelope[0].length-6] ^= 1;
    String tampered=Codec.toText(LicenseKey.PREFIX,Codec.envelope((byte)1,envelope[0],envelope[1]));
    assertEquals(LicenseValidationResult.Status.INVALID_SIGNATURE,new LicenseVerifier().verifyEntitlement(tampered).getStatus());
  }
  @Test public void rejectsMalformedPayloadsAndUnsafeBounds() throws Exception {
    byte[] valid=payload(START+100,START,START+50).toBytes();
    rejects(Arrays.copyOf(valid,valid.length-1)); rejects(Arrays.copyOf(valid,valid.length+1));
    byte[] oversized=new byte[LicensePayload.MAX_ENTITLEMENT_PAYLOAD_BYTES+1]; oversized[0]=4; rejects(oversized);
    // version, key id (1 + 17 bytes), license id, customer length: the customer's first byte is at 37
    byte[] badUtf=valid.clone(); badUtf[37]=(byte)0xff; rejects(badUtf);
    // Find the canonical core ID then make it an invalid uppercase id.
    byte[] badId=valid.clone(); byte[] core="pdi.core".getBytes("US-ASCII");
    for(int n=0;n<badId.length-core.length;n++) if(Arrays.equals(Arrays.copyOfRange(badId,n,n+core.length),core)) {badId[n]='P';break;}
    rejects(badId);
  }
  @Test public void duplicateAndCoreMismatchNeverEnterSnapshot() {
    for(List<EntitlementGrant> grants:Arrays.asList(
      Arrays.asList(new EntitlementGrant(PLUGIN,START,0)),
      Arrays.asList(new EntitlementGrant(EntitlementId.CORE,START,0),new EntitlementGrant(EntitlementId.CORE,START,0)),
      Arrays.asList(new EntitlementGrant(EntitlementId.CORE,START+1,0)))) {
      try {LicensePayload.withEntitlements(UUID.randomUUID(),"c","ce",START,0,InstanceLimit.NONE,false,UUID.randomUUID(),1,grants);fail();}
      catch(IllegalArgumentException expected) { }
    }
  }
}
