# Golden license files (TEST ONLY)

Licenses in every format PDI has issued so far, stored byte for byte. The tests check that the license code reads
each one exactly as before, so a later change can't quietly break licenses customers already have.

**Everything here is signed with a key pair made only for these tests.** `TEST-ONLY-public-key.der` is its public
half. The private half is not in any repository; it is not needed to run the tests. These files are worthless as
licenses: PDI's built-in key doesn't accept them.

## The files

All times are UTC. The tests check at **T = 2027-06-01T00:00:00Z**. The customer is `TEST-ONLY Golden Customer`,
edition `ee`; license ids are `7e570000-0000-4000-8000-00000000000N`.

| File | Format | What it is |
|---|---|---|
| `v1-key.txt` | key, payload v1 | no process limit, issued 2026-12-01, ends 2099-01-01 |
| `v1-perpetual-key.txt` | key, v1 | never ends |
| `v2-key.txt` | key, v2 | limit of 3 PDI processes, counted in a shared folder, hard |
| `v3-trial-key.txt` | key, v3 | trial as issued: waiting for its first activation (end 0), limit 1 |
| `v2-bad-signature-key.txt` | key, v2 | `v2-key.txt` with one letter of the customer changed after signing |
| `v9-unknown-version-key.txt` | key, "v9" | correctly signed, but a payload version no PDI knows |
| `v1-bound.helixact` | activation, v1 | `v1-key` activated for the golden machine |
| `v1-unbound.helixact` | activation, v1 | `v1-key`, unbound (containers) |
| `v1-perpetual-bound.helixact` | activation, v1 | perpetual, golden machine |
| `v2-bound.helixact`, `v2-unbound.helixact` | activation, v2 | `v2-key`, bound and unbound |
| `v3-trial-bound.helixact`, `v3-trial-unbound.helixact` | activation, v3 | trial started T-10 days, ends T+20 days |
| `v3-trial-ended-bound.helixact` | activation, v3 | trial ended T-1 day (trials have no grace) |
| `v1-expired-unbound.helixact` | activation, v1 | ended T-30 days: past the 14-day grace |
| `v1-grace-unbound.helixact` | activation, v1 | ended T-5 days: in the 14-day grace until T+9 days |
| `v2-grace-bound.helixact` | activation, v2 | the same, with a process limit, bound |
| `v1-bad-signature-bound.helixact` | activation, v1 | `v1-bound` with one letter of the customer changed after signing |
| `v1-key.request` | request (HELIXREQ-) | the request `license.sh request v1-key.txt` makes on the golden machine |
| `v1-bound.release` | release code (HELIXREL-) | what `license.sh deactivate` prints for `v1-bound` |
| `v4-pdi-key.txt`, `v4-pdi-bound.helixact` | key and activation, v4 | PDI core to 2099, `plugin.example` for 10 machines, limit of 3 processes; signed naming the test key |
| `v4-helix-key.txt`, `v4-helix-unbound.helixact` | key and activation, v4 | Helix without PDI: `helix.core` for 3 workers, `helix.studio-reporting`, `plugin.example` for 10 machines |
| `v4-grace-unbound.helixact` | activation, v4 | ended T-5 days (in the grace); `plugin.short` ended T-20 days, before the license |
| `v4-trial-key.txt`, `v4-trial-unbound.helixact` | key and activation, v4 | Helix trial with a plugin, waiting / started T-10 days |
| `v4-bad-signature-key.txt` | key, v4 | `v4-pdi-key.txt` with one letter of the customer changed after signing |
| `v4-unknown-key-key.txt` | key, v4 | signed by, and naming, a key that is not the test key (made for the moment and thrown away) |
| `golden-machine.fingerprint` | fingerprint | the golden machine hashed for license 1 |
| `SHA256SUMS` | | checksums of the files above; a test fails when one changes |
| `expected.tsv` | | what this branch's code reads from each file (accepted or refused, reason, grace, trial end, limit) |

The golden machine and the other machine are made up (`GoldenLicenses.goldenMachine()` / `otherMachine()`):
Linux, machine id `test-only-machine-id-0001`, host `test-only-host`, one network card.

## How they were made

Once, on 2026-12-21, with `GoldenLicenseGenerator` (test sources of the 9.4 branch, the only line that can write
trials) and a new EC P-256 key pair:

```
java -cp target/classes:target/test-classes com.crosswalkdata.license.GoldenLicenseGenerator \
  <private key file outside the repository> src/test/resources/com/crosswalkdata/license/golden
```

The v4 files were added on 2026-12-22, after the final v4 layout (`docs/licensing/license-format-v4.md`), with the
same key, by `GoldenLicenseGenerator <key> <folder> --v4`, which writes only the `v4-*` files and appends their
checksums; it never replaces a file.

ECDSA signatures are randomized, so running it again gives different files. Don't, unless the golden files are
deliberately replaced; every branch must then get the same new files.

The same files are in the 9.4 and 10.1 branches. Only `expected.tsv` differs: 10.1 doesn't know trials and refuses
the v3 files.

## When a test fails

`GoldenLicenseCompatibilityTest` lists each file read differently than `expected.tsv` says. That means customers'
existing licenses would be treated differently. Decide whether that is intended before changing `expected.tsv`.
`-Dgolden.print=true` prints what the code reads now, in the format of `expected.tsv`.

`license/src/test/compat/run-matrix.sh` (9.4 branch) runs the same files against every published license jar and
the license code of the 9.4 and 10.1 branches and PR #153.
