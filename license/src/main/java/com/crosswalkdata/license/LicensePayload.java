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

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * The data a license key carries: who it is for, the edition, the term, and optionally an {@link InstanceLimit}
 * (how many PDI processes may run at once). Machine binding is the {@link Activation}'s business.
 * <p>
 * A payload without a limit is written as format version 1, byte for byte as before limits existed, so every key
 * and activation issued then keeps its signature; one with a limit is version 2.
 */
public final class LicensePayload {

  /** Paid payloads with instance limits use version 2; trial payloads use version 3 below. */
  public static final byte FORMAT_VERSION = 2;
  /** Trial payloads require a trial-aware verifier; old clients reject version 3. */
  static final byte FORMAT_VERSION_TRIAL = 3;
  public static final long TRIAL_MILLIS = 30L * 24 * 60 * 60 * 1000;
  /** A payload without an instance limit. */
  static final byte FORMAT_VERSION_NO_LIMIT = 1;

  private static final long DAY_MILLIS = 24L * 60 * 60 * 1000;

  private final UUID licenseId;
  private final String customerId;
  private final String edition;
  private final long issuedAt;
  /** Epoch millis, or 0 for a perpetual (non-expiring) license. */
  private final long expiresAt;
  private final InstanceLimit instanceLimit;
  private final boolean trial;
  public static final byte FORMAT_VERSION_ENTITLEMENTS = 4;
  public static final int MAX_ENTITLEMENT_PAYLOAD_BYTES = 16 * 1024;
  public static final int MAX_ENTITLEMENTS = 128;
  private final UUID organizationId;
  private final long revision;
  private final java.util.List<EntitlementGrant> entitlements;
  /** v4 only: the id of the key that signs this payload ({@link TrustedKeys}); null until the issuer sets it. */
  private final String keyId;

  /** A license without an instance limit. */
  public LicensePayload( UUID licenseId, String customerId, String edition, long issuedAt, long expiresAt ) {
    this( licenseId, customerId, edition, issuedAt, expiresAt, InstanceLimit.NONE );
  }

  public LicensePayload( UUID licenseId, String customerId, String edition, long issuedAt, long expiresAt,
                         InstanceLimit instanceLimit ) {
    this( licenseId, customerId, edition, issuedAt, expiresAt, instanceLimit, false );
  }

  private LicensePayload( UUID licenseId, String customerId, String edition, long issuedAt, long expiresAt,
                          InstanceLimit instanceLimit, boolean trial ) {
    this(licenseId, customerId, edition, issuedAt, expiresAt, instanceLimit, trial, null, 0,
      java.util.Collections.emptyList(), null);
  }

  private LicensePayload(UUID licenseId, String customerId, String edition, long issuedAt, long expiresAt,
      InstanceLimit instanceLimit, boolean trial, UUID organizationId, long revision,
      java.util.List<EntitlementGrant> grants, String keyId) {
    if (trial && expiresAt < 0) throw new IllegalArgumentException("Invalid trial expiry");
    this.organizationId = organizationId;
    this.revision = revision;
    if (keyId != null && (organizationId == null || !TrustedKeys.isKeyId(keyId))) {
      throw new IllegalArgumentException("Invalid signing key id");
    }
    this.keyId = keyId;
    if (organizationId != null) {
      if (organizationId.equals(new UUID(0, 0)) || revision < 1 || issuedAt < 0 || expiresAt < 0
          || (expiresAt != 0 && expiresAt <= issuedAt) || grants.isEmpty() || grants.size() > MAX_ENTITLEMENTS) {
        throw new IllegalArgumentException("Invalid entitlement snapshot");
      }
      java.util.TreeMap<EntitlementId, EntitlementGrant> sorted = new java.util.TreeMap<>();
      for (EntitlementGrant grant : grants) {
        if (sorted.put(grant.getId(), grant) != null) throw new IllegalArgumentException("Duplicate entitlement id");
        if (grant.getEffectiveAt() < issuedAt || (trial && (grant.getExpiresAt() != expiresAt || grant.getEffectiveAt() != issuedAt))) {
          throw new IllegalArgumentException("Entitlement must respect issue time and trial deadline");
        }
      }
      checkFamilies(sorted, issuedAt, expiresAt);
      this.entitlements = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(sorted.values()));
    } else {
      this.entitlements = java.util.Collections.emptyList();
    }
    this.trial = trial;
    this.licenseId = Objects.requireNonNull( licenseId, "licenseId" );
    this.customerId = Objects.requireNonNull( customerId, "customerId" );
    this.edition = Objects.requireNonNull( edition, "edition" );
    this.issuedAt = issuedAt;
    this.expiresAt = expiresAt;
    this.instanceLimit = Objects.requireNonNull( instanceLimit, "instanceLimit" );
  }

  /** expiresAt zero is an entitlement awaiting its first issuer-controlled activation. */
  public static LicensePayload trial(UUID id, String customer, String edition, long issuedAt, long expiresAt,
                                     InstanceLimit limit) {
    return new LicensePayload(id, customer, edition, issuedAt, expiresAt, limit, true);
  }

  /** Explicit opt-in: existing constructors continue to produce v1-v3 byte-for-byte. */
  public static LicensePayload withEntitlements(UUID id, String customer, String edition, long issuedAt,
      long expiresAt, InstanceLimit limit, boolean trial, UUID organizationId, long revision,
      java.util.List<EntitlementGrant> grants) {
    return new LicensePayload(id, customer, edition, issuedAt, expiresAt, limit, trial,
      Objects.requireNonNull(organizationId, "organizationId"), revision, Objects.requireNonNull(grants, "grants"), null);
  }
  /**
   * Product family rules of v4: at least one core ({@code pdi.core} or {@code helix.core}); every core lies within
   * the license term and at least one covers it exactly; {@code pdi.*} needs {@code pdi.core}, {@code helix.*} needs
   * {@code helix.core}, any other grant one of the two ({@link EntitlementId#eligibleCores()}).
   */
  private static void checkFamilies(java.util.Map<EntitlementId, EntitlementGrant> grants, long issuedAt, long expiresAt) {
    boolean coversTerm = false;
    for (EntitlementGrant grant : grants.values()) {
      if (grant.getId().isCore()) {
        if (grant.getEffectiveAt() < issuedAt
            || (expiresAt != 0 && (grant.getExpiresAt() == 0 || grant.getExpiresAt() > expiresAt))) {
          throw new IllegalArgumentException("A core grant must lie within the license term");
        }
        coversTerm |= grant.getEffectiveAt() == issuedAt && grant.getExpiresAt() == expiresAt;
      }
      boolean hasCore = false;
      for (EntitlementId core : grant.getId().eligibleCores()) hasCore |= grants.containsKey(core);
      if (!hasCore) {
        throw new IllegalArgumentException("Grant " + grant.getId() + " needs one of " + grant.getId().eligibleCores());
      }
    }
    if (!coversTerm) throw new IllegalArgumentException("Explicit core grant must match the core term");
  }

  /** The same payload, to be signed by the key with this id (v4 only); null removes the id. */
  public LicensePayload withKeyId(String keyId) {
    if (!hasEntitlements()) throw new IllegalStateException("Only v4 payloads name their signing key");
    return new LicensePayload(licenseId, customerId, edition, issuedAt, expiresAt, instanceLimit, trial,
      organizationId, revision, entitlements, keyId);
  }
  /** v4: the id of the key that signs this payload, or null when not set yet; always null for v1 to v3. */
  public String getKeyId() { return keyId; }
  /** Equal apart from the signing key id: the same license content, possibly signed by another trusted key. */
  public boolean sameContent(LicensePayload other) {
    if (other == null) return false;
    if (!hasEntitlements() || !other.hasEntitlements()) return equals(other);
    return withKeyId(null).equals(other.withKeyId(null));
  }
  public boolean hasEntitlements() { return organizationId != null; }
  public UUID getOrganizationId() { return organizationId; }
  public long getRevision() { return revision; }
  public java.util.List<EntitlementGrant> getEntitlements() { return entitlements; }
  public java.util.Optional<EntitlementGrant> entitlement(EntitlementId id) {
    return entitlements.stream().filter(grant -> grant.getId().equals(id)).findFirst();
  }
  public boolean isTrial() { return trial; }
  public boolean isTrialPending() { return trial && expiresAt == 0; }

  public LicensePayload startTrial(long firstActivation) {
    if (!isTrialPending()) throw new IllegalStateException("Trial already started or not a trial");
    long deadline = Math.addExact(firstActivation, TRIAL_MILLIS);
    if (!hasEntitlements()) return trial(licenseId, customerId, edition, issuedAt, deadline, instanceLimit);
    java.util.List<EntitlementGrant> started = new java.util.ArrayList<>();
    for (EntitlementGrant grant : entitlements) {
      started.add(grant.withTerm(grant.getEffectiveAt(), deadline));
    }
    return new LicensePayload(licenseId, customerId, edition, issuedAt, deadline, instanceLimit,
      true, Objects.requireNonNull(organizationId), revision, started, keyId);
  }

  public UUID getLicenseId() {
    return licenseId;
  }

  public String getCustomerId() {
    return customerId;
  }

  public String getEdition() {
    return edition;
  }

  public long getIssuedAt() {
    return issuedAt;
  }

  public long getExpiresAt() {
    return expiresAt;
  }

  /** How many PDI processes may run at once; {@link InstanceLimit#NONE} for licenses without a limit. */
  public InstanceLimit getInstanceLimit() {
    return instanceLimit;
  }

  public boolean isPerpetual() {
    return !trial && expiresAt <= 0;
  }

  /**
   * Whole days until the license expires, counting a part of a day as a day (1 on its last day), 0 or less once it
   * has expired, {@link Long#MAX_VALUE} for a perpetual license.
   */
  public long daysLeft( long now ) {
    if ( isPerpetual() || isTrialPending() ) {
      return Long.MAX_VALUE;
    }
    long left = expiresAt - now;
    return left <= 0 ? left / DAY_MILLIS : ( left + DAY_MILLIS - 1 ) / DAY_MILLIS;
  }

  /** The expiry as a date ({@code 2027-10-19}, UTC), or {@code perpetual}. */
  public String expiryDate() {
    return isTrialPending() ? "awaiting first activation" : isPerpetual() ? "perpetual"
      : java.time.Instant.ofEpochMilli( expiresAt ).atZone( java.time.ZoneOffset.UTC ).toLocalDate().toString();
  }

  /**
   * Serializes to the signed byte form: 1-byte format version, 16-byte license id, length-prefixed
   * customerId and edition (UTF-8), 8-byte issuedAt, 8-byte expiresAt; version 2 adds the instance limit:
   * 4-byte maximum, 1-byte counting, 1-byte flags (bit 0: soft limit). Version 4 is described byte by byte in
   * {@code docs/licensing/license-format-v4.md}.
   */
  /** Canonical representation for issuer operation hashes; this is unsigned data, never authorization proof. */
  public byte[] toCanonicalBytes() { return toBytes(); }

  byte[] toBytes() {
    byte[] customerIdBytes = encodeText(customerId, hasEntitlements());
    byte[] editionBytes = encodeText(edition, hasEntitlements());
    if ( customerIdBytes.length > Short.MAX_VALUE ) {
      throw new IllegalArgumentException( "customerId is too long to encode" );
    }
    if ( editionBytes.length > 0xFF ) {
      throw new IllegalArgumentException( "edition is too long to encode" );
    }

    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    try ( DataOutputStream out = new DataOutputStream( buffer ) ) {
      out.writeByte( hasEntitlements() ? FORMAT_VERSION_ENTITLEMENTS : trial ? FORMAT_VERSION_TRIAL : instanceLimit.isLimited() ? FORMAT_VERSION : FORMAT_VERSION_NO_LIMIT );
      if ( hasEntitlements() ) {
        // v4: the signing key id comes first, so a reader can pick the key before reading anything else
        byte[] keyIdBytes = keyId == null ? new byte[ 0 ] : keyId.getBytes( StandardCharsets.US_ASCII );
        out.writeByte( keyIdBytes.length );
        out.write( keyIdBytes );
      }
      out.writeLong( licenseId.getMostSignificantBits() );
      out.writeLong( licenseId.getLeastSignificantBits() );
      out.writeShort( customerIdBytes.length );
      out.write( customerIdBytes );
      out.writeByte( editionBytes.length );
      out.write( editionBytes );
      out.writeLong( issuedAt );
      out.writeLong( expiresAt );
      if ( hasEntitlements() || trial || instanceLimit.isLimited() ) {
        out.writeInt( instanceLimit.getMax() );
        out.writeByte( instanceLimit.isLimited() ? instanceLimit.getCounting().code : InstanceLimit.Counting.DECLARED.code );
        out.writeByte( instanceLimit.isSoft() ? InstanceLimit.SOFT_FLAG : 0 );
      }
      if (hasEntitlements()) {
        out.writeByte(trial ? 1 : 0);
        out.writeLong(organizationId.getMostSignificantBits());
        out.writeLong(organizationId.getLeastSignificantBits());
        out.writeLong(revision);
        out.writeShort(entitlements.size());
        for (EntitlementGrant grant : entitlements) {
          byte[] id = grant.getId().toString().getBytes(StandardCharsets.US_ASCII);
          out.writeByte(id.length); out.write(id);
          out.writeLong(grant.getEffectiveAt()); out.writeLong(grant.getExpiresAt());
          byte[] unit = grant.getUnit().getBytes(StandardCharsets.US_ASCII);
          out.writeInt(grant.getCount()); out.writeByte(unit.length); out.write(unit);
        }
      }
    } catch ( IOException e ) {
      // writing to an in-memory buffer never actually fails
      throw new UncheckedIOException( e );
    }
    if (hasEntitlements() && buffer.size() > MAX_ENTITLEMENT_PAYLOAD_BYTES) {
      throw new IllegalArgumentException("Entitlement payload too large");
    }
    return buffer.toByteArray();
  }

  static LicensePayload fromBytes( byte[] bytes ) throws LicenseException {
    try ( DataInputStream in = new DataInputStream( new java.io.ByteArrayInputStream( bytes ) ) ) {
      int version = in.readUnsignedByte();
      if ( version != FORMAT_VERSION_NO_LIMIT && version != FORMAT_VERSION && version != FORMAT_VERSION_TRIAL && version != FORMAT_VERSION_ENTITLEMENTS ) {
        throw new LicenseException( "Unsupported license payload version: " + version );
      }
      boolean v4 = version == FORMAT_VERSION_ENTITLEMENTS;
      if (v4 && bytes.length > MAX_ENTITLEMENT_PAYLOAD_BYTES) throw new LicenseException("Entitlement payload too large");
      String keyId = null;
      if (v4) {
        byte[] keyIdBytes = new byte[in.readUnsignedByte()];
        in.readFully(keyIdBytes);
        keyId = decodeText(keyIdBytes, true);
        if (!TrustedKeys.isKeyId(keyId)) throw new LicenseException("Invalid signing key id");
      }
      long msb = in.readLong();
      long lsb = in.readLong();
      UUID licenseId = new UUID( msb, lsb );

      int customerIdLen = in.readUnsignedShort();
      byte[] customerIdBytes = new byte[ customerIdLen ];
      in.readFully( customerIdBytes );
      String customerId = decodeText(customerIdBytes, v4);

      int editionLen = in.readUnsignedByte();
      byte[] editionBytes = new byte[ editionLen ];
      in.readFully( editionBytes );
      String edition = decodeText(editionBytes, v4);

      long issuedAt = in.readLong();
      long expiresAt = in.readLong();

      InstanceLimit limit = InstanceLimit.NONE;
      if ( version == FORMAT_VERSION || version == FORMAT_VERSION_TRIAL || v4 ) {
        int max = in.readInt();
        InstanceLimit.Counting counting = InstanceLimit.Counting.ofCode( in.readUnsignedByte() );
        int flags = in.readUnsignedByte();
        if ( max < 0 || (max == 0 && version != FORMAT_VERSION_TRIAL && !v4) || (flags & ~InstanceLimit.SOFT_FLAG) != 0 ) {
          // a limit of 0 would be written as version 1: this payload wasn't made by the issuer
          throw new LicenseException( "Malformed license payload: instance limit " + max );
        }
        limit = max == 0 ? InstanceLimit.NONE : InstanceLimit.of( max, counting, ( flags & InstanceLimit.SOFT_FLAG ) != 0 );
      }
      if (v4) {
        int kind = in.readUnsignedByte();
        if (kind > 1) throw new LicenseException("Unknown entitlement license kind");
        UUID org = new UUID(in.readLong(), in.readLong());
        long revision = in.readLong();
        int count = in.readUnsignedShort();
        if (count < 1 || count > MAX_ENTITLEMENTS) throw new LicenseException("Invalid entitlement count");
        java.util.List<EntitlementGrant> grants = new java.util.ArrayList<>();
        EntitlementId previous = null;
        for (int n = 0; n < count; n++) {
          int length = in.readUnsignedByte();
          if (length < 1 || length > 64) throw new LicenseException("Invalid entitlement id length");
          byte[] idBytes = new byte[length]; in.readFully(idBytes);
          EntitlementId id = EntitlementId.of(decodeText(idBytes, true));
          if (previous != null && previous.compareTo(id) >= 0) throw new LicenseException("Noncanonical entitlement order");
          long effectiveAt = in.readLong(), grantEnd = in.readLong();
          int grantCount = in.readInt();
          byte[] unit = new byte[in.readUnsignedByte()]; in.readFully(unit);
          grants.add(new EntitlementGrant(id, effectiveAt, grantEnd, grantCount, decodeText(unit, true))); previous = id;
        }
        if (in.available() != 0) throw new LicenseException("Unexpected entitlement trailing data");
        LicensePayload parsed = withEntitlements(licenseId, customerId, edition, issuedAt, expiresAt, limit,
          kind == 1, org, revision, grants).withKeyId(keyId);
        if (!java.util.Arrays.equals(bytes, parsed.toBytes())) throw new LicenseException("Noncanonical entitlement payload");
        return parsed;
      }
      if ( in.available() > 0 ) {
        throw new LicenseException( "Malformed license payload: unexpected trailing data" );
      }
      if (version == FORMAT_VERSION_TRIAL && expiresAt < 0) throw new LicenseException("Invalid trial expiry");
      return new LicensePayload( licenseId, customerId, edition, issuedAt, expiresAt, limit, version == FORMAT_VERSION_TRIAL );
    } catch ( IOException | IllegalArgumentException e ) {
      throw new LicenseException( "Malformed license payload", e );
    }
  }

  private static byte[] encodeText(String value, boolean strict) {
    if (!strict) return value.getBytes(StandardCharsets.UTF_8);
    try {
      java.nio.ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(value));
      byte[] bytes = new byte[encoded.remaining()]; encoded.get(bytes); return bytes;
    } catch (java.nio.charset.CharacterCodingException error) { throw new IllegalArgumentException("Invalid UTF-8 input", error); }
  }

  private static String decodeText(byte[] bytes, boolean strict) throws java.nio.charset.CharacterCodingException {
    if (!strict) return new String(bytes, StandardCharsets.UTF_8);
    return StandardCharsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
      .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();
  }

  @Override
  public String toString() {
    return "LicensePayload{licenseId=" + licenseId + ", customerId=" + customerId + ", edition=" + edition
      + ", issuedAt=" + issuedAt + ", expiresAt=" + ( isPerpetual() ? "perpetual" : expiresAt )
      + ( instanceLimit.isLimited() ? ", instances=" + instanceLimit : "" ) + "}";
  }

  @Override
  public boolean equals( Object o ) {
    if ( this == o ) {
      return true;
    }
    if ( !( o instanceof LicensePayload ) ) {
      return false;
    }
    LicensePayload that = (LicensePayload) o;
    return trial == that.trial && issuedAt == that.issuedAt && expiresAt == that.expiresAt
      && licenseId.equals( that.licenseId ) && customerId.equals( that.customerId )
      && edition.equals( that.edition ) && instanceLimit.equals( that.instanceLimit )
      && Objects.equals(organizationId, that.organizationId) && revision == that.revision && entitlements.equals(that.entitlements)
      && Objects.equals(keyId, that.keyId);
  }

  @Override
  public int hashCode() {
    return Objects.hash( licenseId, customerId, edition, issuedAt, expiresAt, instanceLimit, trial, organizationId, revision, entitlements, keyId );
  }
}
