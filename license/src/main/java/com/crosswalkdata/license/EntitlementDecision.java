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

/**
 * An execution decision from verified activation data; no secret license material.
 * <p>
 * In a v4 license a grant is usable while its own term runs and one of its {@link EntitlementId#eligibleCores()
 * cores} is active. A grant starting at the issue time counts as started up to
 * {@link LicenseVerifier#ISSUE_CLOCK_TOLERANCE_MILLIS} before it (the issuer's clock may be ahead of this one). While a paid license is in its {@value LicenseVerifier#GRACE_PERIOD_DAYS}-day grace period, the
 * grants that were still running when the license ended answer {@link Reason#ALLOWED_IN_GRACE} (allowed, with the end
 * of the grace period as the deadline); grants that ended earlier stay expired.
 */
public final class EntitlementDecision {
  public enum Reason { ALLOWED, LICENSE_MISSING, NOT_ACTIVATED, INVALID_LICENSE, WRONG_MACHINE,
    CLOCK_ROLLBACK, CORE_INACTIVE, ENTITLEMENT_MISSING, ENTITLEMENT_NOT_YET_ACTIVE, ENTITLEMENT_EXPIRED,
    /** Allowed: the license has ended and is in its grace period; the deadline is the end of the grace period. */
    ALLOWED_IN_GRACE }
  private final Reason reason;
  private final EntitlementId required;
  private final long effectiveDeadline;
  private EntitlementDecision(Reason reason, EntitlementId required, long deadline) {
    this.reason = reason; this.required = required; this.effectiveDeadline = deadline;
  }
  static EntitlementDecision evaluate(LicenseValidationResult verified, EntitlementId required, long now) {
    java.util.Objects.requireNonNull(required, "required");
    if (!verified.isValid()) {
      Reason reason;
      switch (verified.getStatus()) {
        case NOT_INSTALLED: reason = Reason.LICENSE_MISSING; break;
        case NOT_ACTIVATED: reason = Reason.NOT_ACTIVATED; break;
        case WRONG_MACHINE: reason = Reason.WRONG_MACHINE; break;
        case CLOCK_ROLLBACK: reason = Reason.CLOCK_ROLLBACK; break;
        case EXPIRED: reason = Reason.CORE_INACTIVE; break;
        default: reason = Reason.INVALID_LICENSE;
      }
      return new EntitlementDecision(reason, required, 0);
    }
    if (verified.getActivation() == null) return new EntitlementDecision(Reason.NOT_ACTIVATED, required, 0);
    LicensePayload payload = verified.getPayload();
    // the license's grace period: paid, ended, and less than the grace period ago (grant ends are exclusive, so the
    // license's last instant already counts as ended here)
    boolean grace = !payload.isTrial() && payload.getExpiresAt() != 0 && now >= payload.getExpiresAt()
      && now < LicenseVerifier.graceEnds(payload);
    long graceEnds = grace ? LicenseVerifier.graceEnds(payload) : 0;
    if (!payload.hasEntitlements()) {
      if (!required.equals(EntitlementId.CORE)) return new EntitlementDecision(Reason.ENTITLEMENT_MISSING, required, payload.getExpiresAt());
      return grace ? new EntitlementDecision(Reason.ALLOWED_IN_GRACE, required, graceEnds)
        : new EntitlementDecision(Reason.ALLOWED, required, payload.getExpiresAt());
    }
    long issued = payload.getIssuedAt();
    // the eligible cores: the latest end among those running, and whether one still runs only in the grace period
    boolean coreLive = false, coreInGrace = false, coreFound = false, unboundedCore = false;
    long coreEnd = -1, latestCoreEnd = 0;
    for (EntitlementId id : required.eligibleCores()) {
      EntitlementGrant core = payload.entitlement(id).orElse(null);
      if (core == null) continue;
      coreFound = true;
      unboundedCore |= core.getExpiresAt() == 0;
      latestCoreEnd = Math.max(latestCoreEnd, core.getExpiresAt());
      if (payload.isTrialPending()) continue;
      if (runs(core, issued, now)) {
        coreLive = true;
        coreEnd = coreEnd == 0 || core.getExpiresAt() == 0 ? 0 : Math.max(coreEnd, core.getExpiresAt());
      } else if (grace && runsInGrace(core, payload, issued, now)) {
        coreInGrace = true;
      }
    }
    if (!coreFound) return new EntitlementDecision(Reason.ENTITLEMENT_MISSING, required, 0);
    if (!coreLive && !coreInGrace) return new EntitlementDecision(Reason.CORE_INACTIVE, required, unboundedCore ? 0 : latestCoreEnd);
    EntitlementGrant grant = payload.entitlement(required).orElse(null);
    if (grant == null) return new EntitlementDecision(Reason.ENTITLEMENT_MISSING, required, 0);
    if (!started(grant, issued, now)) {
      return new EntitlementDecision(Reason.ENTITLEMENT_NOT_YET_ACTIVE, required, end(grant.getExpiresAt(), coreEnd));
    }
    if (coreLive && runs(grant, issued, now)) {
      return new EntitlementDecision(Reason.ALLOWED, required, end(grant.getExpiresAt(), coreEnd));
    }
    if (grace && (runs(grant, issued, now) || runsInGrace(grant, payload, issued, now))) {
      return new EntitlementDecision(Reason.ALLOWED_IN_GRACE, required, graceEnds);
    }
    return new EntitlementDecision(Reason.ENTITLEMENT_EXPIRED, required, end(grant.getExpiresAt(), coreEnd));
  }
  /** Started; a grant that starts at the issue time also counts as started up to 10 minutes before it. */
  private static boolean started(EntitlementGrant grant, long issued, long now) {
    return now >= grant.getEffectiveAt() || (grant.getEffectiveAt() == issued
      && now + LicenseVerifier.ISSUE_CLOCK_TOLERANCE_MILLIS >= grant.getEffectiveAt());
  }
  private static boolean runs(EntitlementGrant grant, long issued, long now) {
    return started(grant, issued, now) && (grant.getExpiresAt() == 0 || now < grant.getExpiresAt());
  }
  /** Ended, but not before the license itself: carried by the license's grace period. */
  private static boolean runsInGrace(EntitlementGrant grant, LicensePayload payload, long issued, long now) {
    return started(grant, issued, now) && grant.getExpiresAt() != 0 && grant.getExpiresAt() >= payload.getExpiresAt();
  }
  /** The earlier of two ends, 0 meaning none; a negative core end means no running core. */
  private static long end(long grantEnd, long coreEnd) {
    if (coreEnd < 0) return grantEnd;
    if (coreEnd == 0) return grantEnd;
    return grantEnd == 0 ? coreEnd : Math.min(grantEnd, coreEnd);
  }
  public boolean isAllowed() { return reason == Reason.ALLOWED || reason == Reason.ALLOWED_IN_GRACE; }
  /** Allowed only because the license is in its grace period. */
  public boolean isInGracePeriod() { return reason == Reason.ALLOWED_IN_GRACE; }
  public Reason getReason() { return reason; }
  public EntitlementId getRequired() { return required; }
  public long getEffectiveDeadline() { return effectiveDeadline; }
  public String getMessage() {
    return "Entitlement " + required + ": " + reason + ". Check core/plugin terms and install the approved activation update.";
  }
}
