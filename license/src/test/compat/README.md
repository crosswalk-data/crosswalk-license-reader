# License compatibility matrix (TEST ONLY)

Every golden license file (`../resources/com/crosswalkdata/license/golden`, see its README) read by every published PDI
license jar, by the license code of the PDI 9.4 and 10.1 branches and of PR #153, and by this library. Purpose: freeze license
compatibility before the format change, so it is visible at once when a change makes some PDI read existing
licenses differently.

```
export COMPAT_PDI_REPO=<a PDI checkout with the COMPAT_REFS fetched>
./run-matrix.sh            # print the table
./run-matrix.sh --check    # and compare it with expected-matrix.md: exit 1 when a cell changed
```

Needs Java 17+, python3, git and gh signed in with read access to the private `crosswalk-data/pdi-build` releases.
Only the license jar is copied out of each release zip (range requests, about 60 KB each), cached in
`~/.cache/pdi-license-compat`. Branch columns are built with javac from `git archive` of the refs in `COMPAT_REFS`, taken from the PDI checkout in `COMPAT_PDI_REPO`
(default `origin/9.4-jdk21-cve`, `origin/10.1-jdk21-cve`, `origin/feat/plugin-entitlements` = PR #153 as drafted,
`origin/feat/license-v4-final` = the final v4 format), so fetch them first. Each column runs in its own JVM with only that jar and the harness (`CompatMatrixColumn`,
`GoldenObservation`, `GoldenLicenses` from `src/test/java`) on the class path. All jars are checked with the golden
test key (`LicenseVerifier(PublicKey)` and the package's test constructor with a fixed clock and a made-up machine),
never with a built-in key.

Columns: `9.4.0.0-349`, `1.0.0`, `1.1.0`, `2.0.0`, `2.1.0` are the jars inside the pdi-build release zips;
`staging-trial-qa` is the jar of the "STAGING ONLY" trial builds of 2026-11-18 (the same jar in the 1.1.0 and 2.1.0
zips). Rows: see `golden/expected.tsv`; clock T = 2027-06-01T00:00:00Z.

The jars of 1.0.0-rc.2 and 2.0.0-rc.2 were never release assets. Add jars by hand with
`COMPAT_EXTRA_JARS="1.0.0-rc.2=/path/to.jar 2.0.0-rc.2=/path/to.jar"` (not part of `expected-matrix.md`).

## Recorded on 2026-12-24, in the license library

The library is the license module moved to the package `com.crosswalkdata.license`. The new `library` column reads
every golden file exactly as `v4-final` does: the package is not part of the format. The PDI columns need a PDI
checkout (`COMPAT_PDI_REPO`), and the harness runs in the PDI package for them.

`PR-153` (`origin/feat/plugin-entitlements`) now holds the final v4 format, since #173 was merged into it, so its v4
rows read like `v4-final`; before that it read them as malformed. No other cell changed.

## Recorded on 2026-12-22, after the final v4 format

`expected-matrix.md` now has the `v4-final` column (this format) and the v4 golden rows. Every cell of the rows above
is unchanged in every column, and `v4-final` reads every v1–v3 file exactly as the 9.4 branch does. Every published
jar and both branches refuse every v4 file with today's message (`Unsupported license payload version: 4`, shown as
"refused: v4"). PR #153 as drafted reads the final layout as malformed (no license in that layout was ever issued).

## Recorded on 2026-12-21, including the rc.2 jars

| golden file | check | clock | machine | 9.4.0.0-349 | 1.0.0 | 1.1.0 | 2.0.0 | 2.1.0 | staging-trial-qa | 1.0.0-rc.2 | 2.0.0-rc.2 | 9.4-branch | 10.1-branch | PR-153 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| v1-key.txt | verify | T | golden | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated | key ok, not activated |
| v1-key.txt | entitlement | T | golden | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v1-perpetual-key.txt | entitlement | T | golden | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v2-key.txt | entitlement | T | golden | refused: v2 | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v3-trial-key.txt | verify | T | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | key ok, not activated | refused: v3 | refused: v3 | key ok, not activated | refused: v3 | key ok, not activated |
| v3-trial-key.txt | entitlement | T | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | ok | refused: v3 | refused: v3 | ok | refused: v3 | ok |
| v2-bad-signature-key.txt | entitlement | T | golden | refused: v2 | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature |
| v9-unknown-version-key.txt | entitlement | T | golden | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 | refused: v9 |
| v1-bound.helixact | verify | T | golden | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v1-bound.helixact | verify | T | other | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine |
| v1-unbound.helixact | verify | T | golden | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v1-unbound.helixact | verify | T | other | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v1-perpetual-bound.helixact | verify | T | golden | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v2-bound.helixact | verify | T | golden | refused: v2 | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v2-bound.helixact | verify | T | other | refused: v2 | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine | wrong machine |
| v2-unbound.helixact | verify | T | golden | refused: v2 | ok | ok | ok | ok | ok | ok | ok | ok | ok | ok |
| v3-trial-bound.helixact | verify | T | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | ok | refused: v3 | refused: v3 | ok | refused: v3 | ok |
| v3-trial-bound.helixact | verify | T+19d | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | ok | refused: v3 | refused: v3 | ok | refused: v3 | ok |
| v3-trial-bound.helixact | verify | T+20d | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | expired | refused: v3 | refused: v3 | expired | refused: v3 | expired |
| v3-trial-unbound.helixact | verify | T | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | ok | refused: v3 | refused: v3 | ok | refused: v3 | ok |
| v3-trial-ended-bound.helixact | verify | T | golden | refused: v3 | refused: v3 | refused: v3 | refused: v3 | refused: v3 | expired | refused: v3 | refused: v3 | expired | refused: v3 | expired |
| v1-expired-unbound.helixact | verify | T | golden | expired | expired | expired | expired | expired | expired | expired | expired | expired | expired | expired |
| v1-grace-unbound.helixact | verify | T | golden | expired | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 |
| v1-grace-unbound.helixact | verify | T+8d | golden | expired | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 |
| v1-grace-unbound.helixact | verify | T+9d | golden | expired | expired | expired | expired | expired | expired | expired | expired | expired | expired | expired |
| v2-grace-bound.helixact | verify | T | golden | refused: v2 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 | ok, grace to 2027-06-10 |
| v1-bad-signature-bound.helixact | verify | T | golden | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature | bad signature |
| v1-key.request | decode | T | golden | read | read | read | read | read | read | read | read | read | read | read |
| v1-bound.release | decode | T | golden | read | read | read | read | read | read | read | read | read | read | read |

What it shows:

- **9.4.0.0-349** reads only v1, and has **no grace period**: a v1 license is refused the moment it ends (rows
  `v1-grace-unbound`). Every later version gives 14 days.
- **1.0.0 to 2.1.0** (all published lines) read v1 and v2, and refuse trials (v3) with "Unsupported license payload
  version: 3". The 10.1 branch is the same.
- Only the 9.4 branch, PR #153 and the staging trial builds read trials.
- Every version refuses an unknown payload version (v9) and a changed signature, and binds to the same machine
  fingerprint: the bound golden activations match the golden machine in every version.
