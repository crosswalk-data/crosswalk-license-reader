/*
 * Copyright (c) 2026 CrossWalk Data. All rights reserved.
 */
package com.crosswalkdata.license;

import java.util.Objects;
import java.util.Optional;

/**
 * What a server shows about its license, from one read: the {@link LicenseState}, the check's result (customer,
 * term, grants) when there is one, and where the license came from. Made by {@link LicenseEnforcement#status()},
 * which is server-safe like {@link LicenseEnforcement#state()}.
 */
public final class LicenseStatus {

  /** Where the license that was checked came from. */
  public enum Source {
    /** Nothing installed. */
    NONE,
    /** The license file ({@link LicenseStore#getLicenseFilePath()}). */
    FILE,
    /** Given inline ({@value LicenseEnforcement#LICENSE_KEY_SYSTEM_PROPERTY} or {@value LicenseEnforcement#LICENSE_KEY_ENV}). */
    INLINE
  }

  private final LicenseState state;
  private final LicenseValidationResult result;
  private final Source source;

  LicenseStatus( LicenseState state, LicenseValidationResult result, Source source ) {
    this.state = Objects.requireNonNull( state, "state" );
    this.result = result;
    this.source = Objects.requireNonNull( source, "source" );
  }

  public LicenseState getState() {
    return state;
  }

  /** The check's result; empty when the license could not be read at all (then the state says why). */
  public Optional<LicenseValidationResult> getResult() {
    return Optional.ofNullable( result );
  }

  /** The license's content when the check got that far (also for an expired license or a clock set back). */
  public Optional<LicensePayload> getPayload() {
    return result == null ? Optional.empty() : Optional.ofNullable( result.getPayload() );
  }

  public Source getSource() {
    return source;
  }

  /** Whether the system clock is earlier than a time already seen on this machine. */
  public boolean isClockSetBack() {
    return result != null && result.getStatus() == LicenseValidationResult.Status.CLOCK_ROLLBACK;
  }

  @Override
  public String toString() {
    return "LicenseStatus{" + state + ", source=" + source + ", status=" + ( result == null ? "UNREADABLE"
      : result.getStatus() ) + "}";
  }
}
