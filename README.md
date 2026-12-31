# crosswalk-license-reader

The offline license reader of CrossWalk Data (`com.crosswalkdata:crosswalk-license`, package
`com.crosswalkdata.license`). It verifies and installs licenses and answers their state, with no network call:

- `LicenseEnforcement.status()`, `state()` and `requireLicensed()` for hosts (PDI, Helix, plugins, the portal);
- the `license` command line (`com.crosswalkdata.license.cli.LicenseCli`);
- the format of license keys, activations, requests and release codes (v1 to v4).

It ships the production license public key, which it trusts and nothing else, and nothing that issues a license. The source is visible; see `LICENSE.txt` for the terms and
`NOTICE.txt` for the files carried over from Apache-2.0 sources.

| Where | What |
|---|---|
| `docs/licensing/library.md` | using the reader, server-safe mode, trusted keys, naming the product |
| `docs/licensing/license-format-v4.md` | the v4 format, product families, counts, key ids |
| `license/src/test/compat` | proves every license issued so far reads the same |

## Build

```
mvn -B verify          # Java 17 or later; tests run on Java 17 and 21 in CI
scripts/version.sh check
```

The version is in `VERSION` (semantic versioning). The default branch carries `X.Y.Z-SNAPSHOT`; every push to it
publishes the SNAPSHOT to GitHub Packages. Releases are made by hand, after review: see `RELEASING.md`.
