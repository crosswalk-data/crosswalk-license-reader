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
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;

public class EntitlementRevisionTest {
  @Rule public TemporaryFolder temp = new TemporaryFolder();
  private String previous;
  private UUID id=UUID.randomUUID(), org=UUID.randomUUID();
  @Before public void setup() {previous=System.getProperty(LicenseStore.FILE_PROPERTY);System.setProperty(LicenseStore.FILE_PROPERTY,temp.getRoot()+"/license");}
  @After public void cleanup() {if(previous==null)System.clearProperty(LicenseStore.FILE_PROPERTY);else System.setProperty(LicenseStore.FILE_PROPERTY,previous);}
  private LicenseValidationResult signed(long revision,long pluginEnd) throws Exception {
    LicensePayload p=TestKeys.dev(LicensePayload.withEntitlements(id,"c","ee",1,0,InstanceLimit.NONE,false,org,revision,
      Arrays.asList(new EntitlementGrant(EntitlementId.CORE,1,0),new EntitlementGrant(EntitlementId.of("plugin.example"),1,pluginEnd))));
    return new LicenseVerifier().verify(Activation.sign(p,UUID.randomUUID(),1,null,TestKeys.devPrivateKey()));
  }
  @Test public void higherRevisionBlocksReplayAndConflictingSameRevision() throws Exception {
    EntitlementRevisions.accept(signed(1,0));EntitlementRevisions.accept(signed(2,0));EntitlementRevisions.accept(signed(2,0));
    for(LicenseValidationResult candidate:Arrays.asList(signed(1,0),signed(2,System.currentTimeMillis()+100000))) {
      try {EntitlementRevisions.accept(candidate);fail("replay accepted");}catch(LicenseException expected) { }
    }
  }
  @Test public void signedLegacyDowngradeCannotEraseWatermark() throws Exception {
    EntitlementRevisions.accept(signed(1,0));
    LicensePayload p=new LicensePayload(id,"c","ee",1,0);
    try {EntitlementRevisions.accept(new LicenseVerifier().verify(Activation.sign(p,UUID.randomUUID(),1,null,TestKeys.devPrivateKey())));fail();}
    catch(LicenseException expected) { }
  }
  @Test public void corruptStateFailsClosed() throws Exception {
    Files.write(Paths.get(temp.getRoot()+"/license.revisions"),Arrays.asList(id+"=bad state"));
    try {EntitlementRevisions.accept(signed(1,0));fail();}catch(LicenseException expected) { }
  }
  @Test public void pluginOnlyUpdateIsInstallableWithoutCoreExtension() throws Exception {
    LicenseValidationResult old=signed(1,0), next=signed(2,0);
    assertTrue(Activator.renews(next,old));assertFalse(Activator.renews(old,next));
    new Activator(new LicenseVerifier()).complete(next.getActivation().encode());
    assertEquals(next.getActivation().encode(),LicenseStore.read().get());
    try {new Activator(new LicenseVerifier()).complete(old.getActivation().encode());fail();}catch(LicenseException expected) { }
    assertEquals(next.getActivation().encode(),LicenseStore.read().get());
  }
}
