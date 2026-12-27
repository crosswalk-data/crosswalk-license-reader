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

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable signed grant data. This object alone is NOT proof of authorization. End is exclusive; zero is unbounded.
 * <p>
 * Each grant also carries a count and a unit: how many of something the grant covers ({@code 3 workers},
 * {@code 10 machines}). A count of 0 means no limit, and then there is no unit. This library only carries the count:
 * the product that owns the grant decides how to enforce it (the Helix core counts the workers it approves, for
 * example). PDI 9.4 enforces no grant count.
 */
public final class EntitlementGrant {
  /** Longest unit name. */
  public static final int MAX_UNIT_LENGTH = 32;
  private static final Pattern UNIT = Pattern.compile("[a-z][a-z0-9-]{0," + (MAX_UNIT_LENGTH - 1) + "}");
  private final EntitlementId id;
  private final long effectiveAt;
  private final long expiresAt;
  private final int count;
  private final String unit;
  /** A grant without a count (no limit). */
  public EntitlementGrant(EntitlementId id, long effectiveAt, long expiresAt) {
    this(id, effectiveAt, expiresAt, 0, "");
  }
  /**
   * @param count how many {@code unit}s the grant covers, or 0 for no limit
   * @param unit  lower-case word such as {@code machines}, {@code workers} or {@code processes}; empty (or null)
   *              exactly when the count is 0
   */
  public EntitlementGrant(EntitlementId id, long effectiveAt, long expiresAt, int count, String unit) {
    this.id = Objects.requireNonNull(id, "id");
    if (effectiveAt < 0 || expiresAt < 0 || (expiresAt != 0 && expiresAt <= effectiveAt)) {
      throw new IllegalArgumentException("Invalid entitlement time window");
    }
    String u = unit == null ? "" : unit;
    if (count < 0) throw new IllegalArgumentException("Invalid entitlement count: " + count);
    if (count == 0 ? !u.isEmpty() : !UNIT.matcher(u).matches()) {
      throw new IllegalArgumentException("Invalid entitlement unit: a count needs a lower-case unit of at most "
        + MAX_UNIT_LENGTH + " characters, and no limit (count 0) has none");
    }
    this.effectiveAt = effectiveAt;
    this.expiresAt = expiresAt;
    this.count = count;
    this.unit = u;
  }
  public EntitlementId getId() { return id; }
  public long getEffectiveAt() { return effectiveAt; }
  public long getExpiresAt() { return expiresAt; }
  /** How many {@link #getUnit() units} the grant covers; 0 = no limit. */
  public int getCount() { return count; }
  /** What {@link #getCount()} counts ({@code machines}, {@code workers}, ...); empty when there is no limit. */
  public String getUnit() { return unit; }
  public boolean isCounted() { return count > 0; }
  /** The same grant, with another term (count and unit kept). */
  public EntitlementGrant withTerm(long effectiveAt, long expiresAt) {
    return new EntitlementGrant(id, effectiveAt, expiresAt, count, unit);
  }
  public boolean isActive(long now) { return now >= effectiveAt && (expiresAt == 0 || now < expiresAt); }
  @Override public boolean equals(Object other) {
    if (!(other instanceof EntitlementGrant)) return false;
    EntitlementGrant that = (EntitlementGrant)other;
    return id.equals(that.id) && effectiveAt == that.effectiveAt && expiresAt == that.expiresAt
      && count == that.count && unit.equals(that.unit);
  }
  @Override public int hashCode() { return Objects.hash(id, effectiveAt, expiresAt, count, unit); }
  @Override public String toString() {
    return id + "[" + effectiveAt + ".." + (expiresAt == 0 ? "" : Long.toString(expiresAt)) + (count == 0 ? "" : ", " + count + " " + unit) + "]";
  }
}
