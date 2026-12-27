package com.crosswalkdata.license;

/** A running trial process must not continue indefinitely after its signed deadline. */
final class TrialDeadline {
  private static final java.util.concurrent.ScheduledExecutorService TIMER =
    java.util.concurrent.Executors.newSingleThreadScheduledExecutor(task -> {
      Thread thread = new Thread(task, "pdi-trial-expiry"); thread.setDaemon(true); return thread;
    });
  private static boolean watching;
  /** How often enforce was called: tests check that the server-safe path never calls it. */
  private static final java.util.concurrent.atomic.AtomicInteger CALLS = new java.util.concurrent.atomic.AtomicInteger();
  static int calls() { return CALLS.get(); }
  static synchronized void enforce(long deadline) {
    CALLS.incrementAndGet();
    if (watching) return;
    watching = true;
    TIMER.schedule(() -> checkDeadline(deadline), Math.max(0, deadline-System.currentTimeMillis()),
      java.util.concurrent.TimeUnit.MILLISECONDS);
  }
  private static void checkDeadline(long originalDeadline) {
    // switched to server-safe mode after the timer started (a server embedding PDI): never end the process there
    if (LicenseEnforcement.isServerSafe()) return;
    try {
      LicenseValidationResult current = LicenseEnforcement.check();
      if (current.isValid() && current.getPayload() != null) {
        if (!current.getPayload().isTrial()) return; // A paid activation was installed meanwhile.
        long remaining = current.getPayload().getExpiresAt() - System.currentTimeMillis();
        if (remaining > 0) {
          TIMER.schedule(() -> checkDeadline(originalDeadline), remaining, java.util.concurrent.TimeUnit.MILLISECONDS);
          return;
        }
      }
    } catch (LicenseException ignored) { /* Missing or invalid replacement cannot extend a trial. */ }
    System.err.println("The 30-day " + ProductTexts.product() + " trial has ended. No grace period applies. Install a paid license to continue.");
    System.exit(1); // Runs normal JVM shutdown hooks, including process-slot cleanup.
  }
}
