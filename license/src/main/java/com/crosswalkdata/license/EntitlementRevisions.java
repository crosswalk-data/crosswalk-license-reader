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

import java.io.*;
import java.nio.file.*;
import java.nio.channels.*;
import java.security.MessageDigest;
import java.util.Properties;

/**
 * Local anti-replay watermark; cannot revoke rights on machines which never received a newer revision.
 * <p>
 * Kept in {@code <license file>.revisions} (with a {@code .lock} file) next to the installed license. When that
 * folder can't be written (a license mounted read-only in a container, for example), a recorded state that is there
 * is still compared with, but nothing new is recorded: the license works, without this local protection. A state file
 * that can't be read or parsed still refuses the license.
 */
final class EntitlementRevisions {
  private EntitlementRevisions() { }
  static synchronized void accept(LicenseValidationResult verified) throws LicenseException {
    if (!verified.isValid() || verified.getActivation() == null) throw new LicenseException("Only verified activations can update revision state");
    LicensePayload p = verified.getPayload();
    Path state = LicenseStore.getLicenseFilePath().toAbsolutePath().normalize().resolveSibling(
      LicenseStore.getLicenseFilePath().getFileName() + ".revisions");
    if (!p.hasEntitlements() && !Files.exists(state)) return;
    String key = p.getLicenseId().toString();
    Path temp = null;
    try {
      String value = p.hasEntitlements() ? value(p) : null;
      FileChannel channel;
      try {
        Files.createDirectories(state.getParent());
        channel = FileChannel.open(state.resolveSibling(state.getFileName() + ".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
      } catch (IOException readOnly) {
        // nowhere to record: compare with what is recorded, if anything, and go on
        compare(read(state), key, value, p);
        return;
      }
      try (FileChannel lockChannel = channel; FileLock lock = lockChannel.lock()) {
        Properties revisions = read(state);
        if (!compare(revisions, key, value, p)) return;
        revisions.setProperty(key, value);
        try {
          temp = Files.createTempFile(state.getParent(), ".license-revision-", ".tmp");
        } catch (IOException readOnly) {
          return;   // the lock file could be written but the folder can't take new files: record nothing
        }
        try (OutputStream output = Files.newOutputStream(temp)) { revisions.store(output, "Verified entitlement revisions"); }
        LicenseStore.lockDownPermissions(temp);
        try (FileChannel output = FileChannel.open(temp, StandardOpenOption.WRITE)) { output.force(true); }
        Files.move(temp, state, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        temp = null;
      }
    } catch (IOException | java.security.NoSuchAlgorithmException | IllegalArgumentException error) {
      throw new LicenseException("Cannot validate durable entitlement revision state", error);
    } finally {
      if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) { }
    }
  }

  /** The recorded value of a v4 payload: organization, revision and a digest of its content (signing key aside). */
  private static String value(LicensePayload p) throws java.security.NoSuchAlgorithmException {
    String digest = java.util.Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(p.withKeyId(null).toBytes()));
    return p.getOrganizationId() + ":" + p.getRevision() + ":" + digest;
  }

  private static Properties read(Path state) throws IOException {
    Properties revisions = new Properties();
    if (Files.exists(state)) {
      if (Files.size(state) > 1024 * 1024) throw new IOException("Revision state too large");
      try (InputStream input = Files.newInputStream(state)) { revisions.load(input); }
    }
    return revisions;
  }

  /**
   * Refuses an older or conflicting revision, and a legacy license where a v4 one was recorded.
   * @return whether {@code value} is new and should be recorded
   */
  private static boolean compare(Properties revisions, String key, String value, LicensePayload p) throws LicenseException, IOException {
    String previous = revisions.getProperty(key);
    if (!p.hasEntitlements()) {
      if (previous != null) throw new LicenseException("Refused legacy downgrade of an entitlement license");
      return false;
    }
    if (previous != null) {
      String[] fields = previous.split(":", -1);
      if (fields.length != 3) throw new IOException("Malformed entitlement revision state");
      long revision;
      try { revision = Long.parseLong(fields[1]); } catch (NumberFormatException error) { throw new IOException("Malformed entitlement revision state", error); }
      if (!fields[0].equals(p.getOrganizationId().toString()) || p.getRevision() < revision
          || (p.getRevision() == revision && !previous.equals(value))) {
        throw new LicenseException("Refused older or conflicting entitlement revision");
      }
      if (previous.equals(value)) return false;
    }
    return true;
  }
}
