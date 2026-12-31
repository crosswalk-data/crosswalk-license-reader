# Releasing the license reader

The reader is `com.crosswalkdata:crosswalk-license`. Versions follow [Semantic Versioning](https://semver.org):
`MAJOR.MINOR.PATCH`, with an optional pre-release suffix (`1.2.0-rc.1`).

- **MAJOR**: an incompatible change: a removed or changed public class or method, a setting's name or meaning, the
  `license` command's commands or exit codes, or a license format this version can no longer read
- **MINOR**: new, backwards-compatible functionality (a new license format the reader also reads, a new call)
- **PATCH**: backwards-compatible fixes only

## Where the version lives

`VERSION`, at the root, is the single source of truth. `main` always carries the **next** version as a snapshot
(`0.1.0-SNAPSHOT`); only a release commit, tagged `vX.Y.Z`, carries a plain version. `scripts/version.sh` copies it
into `pom.xml` and `license/pom.xml`, and CI fails when they disagree:

```
scripts/version.sh                    # 0.1.0-SNAPSHOT
scripts/version.sh check              # what CI runs
scripts/version.sh next minor         # 0.2.0-SNAPSHOT
```

## Builds

| Build | When | Result |
|---|---|---|
| Pull request | each push to a pull request | build and tests on Java 17 and 21 |
| Snapshot | each push to `main` | `X.Y.Z-SNAPSHOT` in this repository's GitHub Packages (`build.yml`, `packages` job) |
| Release | run by hand (below) | tag `vX.Y.Z`, `X.Y.Z` in GitHub Packages, and a GitHub release with `crosswalk-license-X.Y.Z.jar` and its `.sha256` |

## Cutting a release

Only with the user's yes.

1. Merge what goes in, and make sure `main` is green.
2. **Actions › release › Run workflow** on `main`:
   - **version**: empty releases `VERSION` without `-SNAPSHOT`; or give one, such as `1.0.0` or `1.1.0-rc.1`
   - **next**: where `main` goes afterwards: `minor` (default), `patch` or `major`
3. The workflow:
   - builds and tests that exact version on Java 17 and 21;
   - checks that the jar holds the production public key (`com/crosswalkdata/license/license-public-key.der`, by its
     SHA-256) and no other key material (`.der`, `.pem`, `.key`, `.p12`, `.jks`, anything named "private");
   - pushes `Release X.Y.Z` (tagged `vX.Y.Z`) and `Next development version` to `main` in one atomic push. If `main`
     moved during the run, the push is refused and nothing is published: run it again;
   - from the tag, deploys `X.Y.Z` to GitHub Packages and publishes the GitHub release.
4. If the last step fails after the tag was pushed, use **Re-run failed jobs**: it runs again from the tag without
   tagging again. A version already in GitHub Packages can't be replaced; if only the GitHub release is missing,
   create it by hand from the tag with the jar from the run's `release-jar` artifact.

A pre-release (`X.Y.Z-rc.N`) is published as a GitHub pre-release, and `main` stays on `X.Y.Z-SNAPSHOT`. The bump
commits are pushed with the workflow token, so they don't start a new snapshot build; the next push does.

## After a release

Hosts move from the snapshot to the release in their own pull requests: the private issuing tool
(crosswalk-data/crosswalk-license), the Helix server (`crosswalk-license.version` in pentaho-platform's
`extensions/pom.xml`), and PDI.
