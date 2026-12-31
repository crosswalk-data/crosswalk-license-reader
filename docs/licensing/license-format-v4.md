# License payload format v4 (final layout)

Format v4 is the license payload with an organization, a revision and a list of grants (one per product: the PDI or
Helix core and each plugin). This document describes its final layout byte by byte. It was changed once before any v4
license was issued (2026-12-22) and is frozen from here on: golden v4 files in
`license/src/test/resources/com/crosswalkdata/license/golden` check every byte.

Formats v1, v2 and v3 are unchanged byte for byte. PDI builds that only know v1 to v3 refuse a v4 license with
`Unsupported license payload version: 4`, and keep the license that is installed.

## Where the payload sits

A v4 payload travels in the same envelopes as v1 to v3, which are unchanged:

- **License key** (`HELIX1-` + base64url, no padding): `[u8 envelope version = 1][u16 payload length][payload]
  [u16 signature length][signature]`.
- **Activation** (`HELIXACT-` + base64url): the same envelope, whose payload is `[u8 activation version = 1]
  [u16 license payload length][license payload][16-byte activation id][i64 activated at][u8 bound]
  [machine fingerprint, if bound]`.

The signature is SHA256withECDSA (DER encoded) over the envelope's payload bytes. All integers are big-endian;
`i64` times are milliseconds since 1970-01-01T00:00:00Z.

## The v4 payload

| Bytes | Field | Rules |
|---|---|---|
| 1 | format version | `4` |
| 1 | key id length *k* | `17` |
| *k* | key id | ASCII `k` + 16 lower-case hex digits: the first 8 bytes of the SHA-256 of the signing public key's X.509 DER encoding. Names the key that signs this license (see "Trusted keys") |
| 16 | license id | UUID, most significant 8 bytes first |
| 2 | customer length *c* | |
| *c* | customer | UTF-8, strictly valid |
| 1 | edition length *e* | |
| *e* | edition | UTF-8, strictly valid |
| 8 | issued at | i64, ≥ 0 |
| 8 | expires at | i64; `0` = never (or, for a trial, waiting for its first activation); else after issued at |
| 4 | process limit | i32, ≥ 0; `0` = no limit |
| 1 | counting | `0` declared, `1` shared folder, `2` license server |
| 1 | flags | bit 0: soft limit; other bits 0 |
| 1 | kind | `0` paid, `1` trial |
| 16 | organization id | UUID, not all zero |
| 8 | revision | i64, ≥ 1; each change of a license raises it |
| 2 | grant count *n* | 1 to 128 |
| | *n* grants, below | sorted by id (byte order), no id twice |

Each grant:

| Bytes | Field | Rules |
|---|---|---|
| 1 | id length *i* | 1 to 64 |
| *i* | id | ASCII, `[a-z][a-z0-9]*(\.[a-z][a-z0-9-]*)+`, e.g. `pdi.core`, `helix.studio-reporting`, `plugin.cdc` |
| 8 | effective at | i64, ≥ issued at |
| 8 | expires at | i64; `0` = never; else after effective at (exclusive end) |
| 4 | count | i32, ≥ 0; `0` = no limit |
| 1 | unit length *u* | `0` when the count is 0; else 1 to 32 |
| *u* | unit | ASCII, `[a-z][a-z0-9-]*`: what the count counts, e.g. `machines`, `workers`, `processes`, `executors` |

Nothing follows the last grant. The whole payload is at most 16 KiB. A reader re-encodes what it read and refuses the
license unless the bytes are identical, so every license has exactly one encoding.

## Rules a v4 license must meet

- **Product families.** The part of an id before the first dot is its family. A license holds at least one core:
  `pdi.core` or `helix.core`. `pdi.*` grants need `pdi.core`; `helix.*` grants need `helix.core`; `plugin.*` grants
  (plugins for either product) and grants of any other family need one of the two. A Helix license without PDI is
  valid.
- **Cores and the license term.** Every core lies within the license term (starts at or after issued at; when the
  license ends, ends no later). At least one core covers the term exactly. The license term drives activation, expiry
  and the grace period, as in v1 to v3.
- **Trials.** Every grant of a trial covers the license term exactly; a pending trial has all ends `0`, and its first
  activation sets them all to 30 days later.
- **Counts.** A count is carried and signed with its grant. In this release only the issuer and readers carry it: PDI
  9.4 enforces no grant count. The product that owns a grant enforces its count later (the Helix core counts the
  workers it approves, for example). The process limit above is separate and works as in v2.

## How a v4 license is read

1. Envelope and payload are parsed; a v4 payload is checked against all rules above.
2. **Signature.** The reader looks the key id up in its trusted key list and checks the signature with that key only.
   An unknown key id is refused (`License is signed with a key this version of PDI does not know (key id …)`). A
   license signed by another key than the one it names fails as a bad signature.
3. **Issue time.** An activation is refused while the reader's clock is more than **10 minutes** before the issue time
   (`ISSUE_CLOCK_TOLERANCE_MILLIS`); within those 10 minutes the license and the grants that start at the issue time
   count as started. Issuers' and customers' clocks differ a little.
4. **Term, grace, machine**: as v1 to v3. A paid license keeps working for 14 days after it ends; a trial has no grace.
5. **Grants** (`LicenseEnforcement.requireEntitlement` / `inspectEntitlement`): a grant is allowed while its own
   term runs and one of its cores runs. During the license's 14 grace days, the grants that were still running when
   the license ended answer `ALLOWED_IN_GRACE` (allowed; the deadline is the end of the grace period); grants that ended
   before the license did stay expired.
6. **Clock check**: as v1 to v3 (refused when the clock went back more than a day); for v4 it also runs when the core
   never ends but a grant does.

## Trusted keys

`TrustedKeys` is the list of public keys a reader accepts v4 signatures from, each known by its key id (derived from
the key, so the id can't disagree with it). The list built into this release holds one key: the key v1 to v3 licenses
have always been checked with. Licenses in v1 to v3 carry no key id and are checked exactly as before, against that
key only, never against other keys of the list.

To move to a new signing key later: ship builds whose list holds both the current and the new key, then sign with the
new key, then (much later) drop the old key from the list. The issuer finds the key id of its signing key itself, by
trying it against the trusted list (`TrustedKeys.idOf(PrivateKey)`); a signing key that isn't in the list is refused
when the issuer starts.

## Installing and local state

- A `.helixact` file dropped into the PDI or Kettle folder that upgrades the installed v1–v3 license to v4 (same
  license id and issue time, running at least as long) is installed at the next start, like a renewal. A v4 license
  is never replaced by a v1–v3 one.
- v4 keeps the highest revision it has seen in `.helix-license.revisions` next to the license. When that folder can't
  be written (a license mounted read-only in a container), v4 still works: a recorded state that exists is still
  compared with, nothing new is recorded. A state file that can't be read refuses the license.

## Server-safe mode

`LicenseEnforcement.setServerSafe(true)` is for license checks inside a long-running server such as Helix. The
server sets it at start-up, before its first license check; the system property `helix.license.server-safe` is no
longer read. Checks give the same answers, but never take a process slot and never start the
timer that ends the process when a trial ends. It is off by default; PDI's own start (Spoon, Pan, Kitchen, Carte)
behaves exactly as before. A trial timer that a PDI check started before the server switched to server-safe mode
doesn't end the process either.

A server asks for a state rather than a yes or no: `LicenseEnforcement.state()` for the license as a whole and
`LicenseEnforcement.state(EntitlementId)` for one grant. The answer (`LicenseState`) is one of:

| State | Meaning | `getEndsAt()` |
|---|---|---|
| `NOT_LICENSED` | nothing installed, not activated, another machine, invalid, clock set back, grant missing | 0 |
| `TRIAL` | a running trial | the trial's end |
| `LICENSED` | licensed, not ending within 30 days | the end, or 0 when it never ends |
| `ENDING` | ending within 30 days, or in the 14-day grace period | the end, or the end of the grace period |
| `ENDED` | a trial, a license past its grace period, or a grant that has ended | the end |

`getReason()` says why, in words an administrator can act on. `state()` works the same in either mode: it never
ends the process, never takes a process slot and never throws (an unreadable license is `NOT_LICENSED`).

## Compatibility

| Reader | v1–v3 licenses | v4 licenses |
|---|---|---|
| Published PDI (9.4.0.0-349, 1.0.0 to 2.1.0) | as before | refused: `Unsupported license payload version: 4` |
| PR #153 as drafted (before this change) | as before | refuses the final layout (never issued) |
| This change | exactly as before (golden files v1–v3 unchanged) | read as above |

`license/src/test/compat/run-matrix.sh` checks every published license jar against every golden file, v4 included.
