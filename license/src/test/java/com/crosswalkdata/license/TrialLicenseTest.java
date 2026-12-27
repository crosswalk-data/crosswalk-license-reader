package com.crosswalkdata.license;

import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class TrialLicenseTest {
  @Test public void stopsExactlyAtThirtyDaysWithoutGrace() throws Exception {
    long start=1700000000000L;
    LicensePayload pending=LicensePayload.trial(UUID.randomUUID(),"Acme","ce",start-100000,0,InstanceLimit.NONE);
    assertTrue(pending.isTrialPending()); assertFalse(pending.isPerpetual());
    LicensePayload payload=pending.startTrial(start);
    assertEquals(start+LicensePayload.TRIAL_MILLIS,payload.getExpiresAt());
    Activation activation=Activation.sign(payload,UUID.randomUUID(),start,null,TestKeys.devPrivateKey());
    assertTrue(new LicenseVerifier(LicenseVerifierTestKey(), id -> null, () -> payload.getExpiresAt()-1).verify(activation).isValid());
    assertEquals(LicenseValidationResult.Status.EXPIRED,new LicenseVerifier(LicenseVerifierTestKey(),id -> null,() -> payload.getExpiresAt()).verify(activation).getStatus());
    assertEquals(payload.getExpiresAt(),LicenseVerifier.graceEnds(payload));
    String warning=LicenseEnforcement.expiryWarning(new LicenseVerifier(LicenseVerifierTestKey(),id -> null,() -> start).verify(activation),start).get();
    assertTrue(warning.contains("No grace period or trial renewal"));
    assertFalse(warning.contains("Ask CrossWalk Data to renew"));
    assertTrue(LicenseEnforcement.advice(new LicenseVerifier(LicenseVerifierTestKey(),id -> null,() -> payload.getExpiresAt()).verify(activation)).contains("No grace period"));
    assertTrue(Activation.decode(activation.encode()).getLicense().isTrial());
    LicensePayload paid=new LicensePayload(UUID.randomUUID(),"Paid","ce",start,start+100);
    Activation paidActivation=Activation.sign(paid,UUID.randomUUID(),start,null,TestKeys.devPrivateKey());
    assertTrue(new LicenseVerifier(LicenseVerifierTestKey(),id -> null,() -> paid.getExpiresAt()+1).verify(paidActivation).isValid());
  }
  @Test public void runningTrialProcessExitsAtItsDeadline() throws Exception {
    java.nio.file.Path home=java.nio.file.Files.createTempDirectory("trial-deadline-test");
    Process process=new ProcessBuilder(System.getProperty("java.home")+"/bin/java", "-Duser.home="+home, TestKeys.keyFileArg(),
      "-cp",System.getProperty("java.class.path"),DeadlineProbe.class.getName()).redirectErrorStream(true).start();
    try {
      assertTrue("Trial process did not stop",process.waitFor(10,java.util.concurrent.TimeUnit.SECONDS));
      assertEquals(1,process.exitValue());
      assertTrue(new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).contains("trial has ended"));
    } finally { process.destroyForcibly(); }
  }
  public static class DeadlineProbe {
    public static void main(String[] args) throws Exception {
      TrialDeadline.enforce(System.currentTimeMillis()+100);
      Thread.sleep(15000);
      System.exit(42);
    }
  }

  private java.security.PublicKey LicenseVerifierTestKey() throws Exception {
    return java.security.KeyFactory.getInstance("EC").generatePublic(new java.security.spec.X509EncodedKeySpec(
      getClass().getResourceAsStream("test-license-public-key.der").readAllBytes()));
  }
  @Test public void pendingTrialCannotBeUsedAsAnInstalledActivation() throws Exception {
    LicensePayload p=LicensePayload.trial(UUID.randomUUID(),"Acme","ce",1,0,InstanceLimit.NONE);
    LicenseKey k=LicenseKey.sign(p,TestKeys.devPrivateKey());
    assertTrue(new LicenseVerifier().verifyEntitlement(k).isValid());
    assertEquals(LicenseValidationResult.Status.NOT_ACTIVATED,new LicenseVerifier().verify(k.encode()).getStatus());
    assertFalse(new LicenseVerifier().verify(Activation.sign(p,UUID.randomUUID(),1,null,TestKeys.devPrivateKey())).isValid());
  }
}
