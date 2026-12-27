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
 * Permanent, exact product identifier; never a display name, edition or wildcard.
 * <p>
 * The part before the first dot is the product family. Each family with a core has its own: {@link #CORE}
 * ({@code pdi.core}) for PDI and {@link #HELIX_CORE} ({@code helix.core}) for Helix. In a v4 license, {@code pdi.*}
 * grants need {@code pdi.core}, {@code helix.*} grants need {@code helix.core}, and {@code plugin.*} grants (plugins
 * that run in either product) need one of the two. Grants of any other family need at least one core.
 */
public final class EntitlementId implements Comparable<EntitlementId> {
  private static final Pattern VALID = Pattern.compile("[a-z][a-z0-9]*(\\.[a-z][a-z0-9-]*)+");
  /** The PDI core. Kept under its first name: plugins and the portal use it. */
  public static final EntitlementId CORE = of("pdi.core");
  public static final EntitlementId PDI_CORE = CORE;
  public static final EntitlementId HELIX_CORE = of("helix.core");
  private final String value;
  private EntitlementId(String value) { this.value = value; }
  public static EntitlementId of(String value) {
    Objects.requireNonNull(value, "entitlement id");
    if (value.length() > 64 || !VALID.matcher(value).matches()) {
      throw new IllegalArgumentException("Invalid entitlement id: use a lower-case product namespace, at most 64 ASCII characters");
    }
    return new EntitlementId(value);
  }
  /** The product family: the part before the first dot ({@code pdi}, {@code helix}, {@code plugin}, ...). */
  public String family() { return value.substring(0, value.indexOf('.')); }
  /** Whether this is the core of a product family ({@code pdi.core} or {@code helix.core}). */
  public boolean isCore() { return equals(PDI_CORE) || equals(HELIX_CORE); }
  /**
   * The cores that make this grant usable, in a v4 license: itself for a core; {@code pdi.core} for {@code pdi.*};
   * {@code helix.core} for {@code helix.*}; either core for {@code plugin.*} and any other family.
   */
  public java.util.List<EntitlementId> eligibleCores() {
    if (isCore()) return java.util.Collections.singletonList(this);
    switch (family()) {
      case "pdi": return java.util.Collections.singletonList(PDI_CORE);
      case "helix": return java.util.Collections.singletonList(HELIX_CORE);
      default: return java.util.Arrays.asList(PDI_CORE, HELIX_CORE);
    }
  }
  @Override public int compareTo(EntitlementId other) { return value.compareTo(other.value); }
  @Override public boolean equals(Object other) { return other instanceof EntitlementId && value.equals(((EntitlementId)other).value); }
  @Override public int hashCode() { return value.hashCode(); }
  @Override public String toString() { return value; }
}
