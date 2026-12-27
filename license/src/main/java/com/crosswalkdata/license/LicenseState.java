/*
 * Copyright (c) 2026 CrossWalk Data. All rights reserved.
 */
package com.crosswalkdata.license;

import java.util.Objects;

/**
 * The answer a long-running server needs about its license or one of its grants: a state, the reason in words and
 * when it ends. Made by {@link LicenseEnforcement#state()} and {@link LicenseEnforcement#state(EntitlementId)}, which
 * never end the process, never take a process slot and never throw for a missing or invalid license: the server
 * decides what to do with the answer.
 */
public final class LicenseState {

  /** The states a server shows and acts on. */
  public enum Kind {
    /** No usable license (or grant): nothing installed, not activated, another machine, invalid, clock set back. */
    NOT_LICENSED,
    /** A running trial. */
    TRIAL,
    /** Licensed, and not ending within {@value LicenseEnforcement#EXPIRY_WARNING_DAYS} days. */
    LICENSED,
    /** Licensed, but ending within {@value LicenseEnforcement#EXPIRY_WARNING_DAYS} days, or in its grace period. */
    ENDING,
    /** It has ended (a trial, a license past its grace period, or a grant). */
    ENDED
  }

  private final Kind kind;
  private final EntitlementId entitlement;
  private final String reason;
  private final long endsAt;

  private LicenseState( Kind kind, EntitlementId entitlement, String reason, long endsAt ) {
    this.kind = Objects.requireNonNull( kind, "kind" );
    this.entitlement = entitlement;
    this.reason = reason == null ? "" : reason;
    this.endsAt = endsAt;
  }

  /** The state of the license as a whole. */
  static LicenseState of( LicenseValidationResult result, long now ) {
    if ( !result.isValid() ) {
      if ( result.getStatus() == LicenseValidationResult.Status.EXPIRED ) {
        return new LicenseState( Kind.ENDED, null, result.getMessage(), endOf( result.getPayload() ) );
      }
      return new LicenseState( Kind.NOT_LICENSED, null, result.getMessage(), 0 );
    }
    LicensePayload payload = result.getPayload();
    String warning = LicenseEnforcement.expiryWarning( result, now ).orElse( "" );
    if ( payload.isTrial() ) {
      return new LicenseState( Kind.TRIAL, null, warning, payload.getExpiresAt() );
    }
    if ( result.isInGracePeriod() ) {
      return new LicenseState( Kind.ENDING, null, warning, result.getGraceEndsAt() );
    }
    return new LicenseState( warning.isEmpty() ? Kind.LICENSED : Kind.ENDING, null, warning, payload.getExpiresAt() );
  }

  /** The state of one grant (for a license without grants: only the PDI core, as everywhere else). */
  static LicenseState of( LicenseValidationResult result, EntitlementId required, long now ) {
    EntitlementDecision decision = EntitlementDecision.evaluate( result, required, now );
    switch ( decision.getReason() ) {
      case ALLOWED:
        break;
      case ALLOWED_IN_GRACE:
        return new LicenseState( Kind.ENDING, required, LicenseEnforcement.expiryWarning( result, now ).orElse( "" ),
          decision.getEffectiveDeadline() );
      case CORE_INACTIVE:
      case ENTITLEMENT_EXPIRED:
        return new LicenseState( Kind.ENDED, required, reason( result, decision ), decision.getEffectiveDeadline() );
      default:
        return new LicenseState( Kind.NOT_LICENSED, required, reason( result, decision ), 0 );
    }
    long end = decision.getEffectiveDeadline();
    if ( result.getPayload().isTrial() ) {
      return new LicenseState( Kind.TRIAL, required, LicenseEnforcement.expiryWarning( result, now ).orElse( "" ),
        end );
    }
    boolean ending = end != 0 && end - now <= LicenseEnforcement.EXPIRY_WARNING_DAYS * DAY_MILLIS;
    return new LicenseState( ending ? Kind.ENDING : Kind.LICENSED, required,
      ending ? "Entitlement " + required + " ends on " + date( end ) + "." : "", end );
  }

  /** A state for a license that could not be read at all (for example an unreadable license file). */
  static LicenseState unreadable( EntitlementId entitlement, String reason ) {
    return new LicenseState( Kind.NOT_LICENSED, entitlement, reason, 0 );
  }

  private static final long DAY_MILLIS = 24L * 60 * 60 * 1000;

  private static String date( long millis ) {
    return java.time.Instant.ofEpochMilli( millis ).atZone( java.time.ZoneOffset.UTC ).toLocalDate().toString();
  }

  private static String reason( LicenseValidationResult result, EntitlementDecision decision ) {
    return result.isValid() ? decision.getMessage() : result.getMessage();
  }

  private static long endOf( LicensePayload payload ) {
    return payload == null ? 0 : payload.getExpiresAt();
  }

  public Kind getKind() {
    return kind;
  }

  /** Whether the work this state is about may run now: a trial, a license, or one that is ending. */
  public boolean isUsable() {
    return kind == Kind.TRIAL || kind == Kind.LICENSED || kind == Kind.ENDING;
  }

  /** The grant asked about, or null for the license as a whole. */
  public EntitlementId getEntitlement() {
    return entitlement;
  }

  /** What to tell an administrator, in a sentence or two; empty when there is nothing to say. */
  public String getReason() {
    return reason;
  }

  /** When it ends or ended (epoch millis), the end of the grace period while in it; 0 when it never ends. */
  public long getEndsAt() {
    return endsAt;
  }

  @Override
  public String toString() {
    return kind + ( entitlement == null ? "" : " " + entitlement ) + ( endsAt == 0 ? "" : " until "
      + date( endsAt ) ) + ( reason.isEmpty() ? "" : ": " + reason );
  }
}
