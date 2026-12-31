# The license reader

One library for the offline license checks. PDI 9.4, 10.1 and 11.1, the license portal and Helix all build
against the same released version, so a license reads the same everywhere.

| Artifact | What | Who uses it |
|---|---|---|
| `com.crosswalkdata:crosswalk-license` | reading and checking licenses, activation, the `license` command line | PDI, Helix, plugins, the portal |

This repository holds only the reader. It ships the production license public key and nothing that issues a license: the issuing tool lives in
a separate, private repository and uses this library.

Java package: `com.crosswalkdata.license`.
Built for Java 17, tested on Java 17 and 21. No runtime dependencies.

## The format does not change

The library was taken from the PDI license module (format v4, with the v1 to v3 formats it reads). Only the package
moved. Licenses, activations, requests and release codes are signed bytes that don't name a package, so every
license issued so far reads the same as before. `license/src/test/compat` proves it: the golden files are read by
every published PDI jar, by the PDI branches and by this library (`library` column of `expected-matrix.md`).

Also unchanged: the setting names (`helix.license.*`, `HELIX_LICENSE*`), the files (`~/.kettle/.helix-license`,
`*.helixact`), the `license` commands and their exit codes.

## Using it

**Host applications** (PDI, the Helix server, the portal) depend on it with the default scope and ship the jar once:

```xml
<dependency>
  <groupId>com.crosswalkdata</groupId>
  <artifactId>crosswalk-license</artifactId>
  <version>${crosswalk-license.version}</version>
</dependency>
```

**Plugins** use the host's copy and must not bundle the jar: `<scope>provided</scope>`.

**Inside a server** (Helix), use `LicenseEnforcement.status()` (the state, the customer, the term and the grants
from one read), `state()` and `state(EntitlementId)`, and call `LicenseEnforcement.setServerSafe(true)` when the server starts,
before its first license check, so that PDI code running in it never ends the process or takes a process slot. See "Server-safe mode" in
`license-format-v4.md`.

**The reader trusts only the licence key it ships with.** `new LicenseVerifier()` (and everything built on it:
`LicenseEnforcement`, `Activator`, the `license` command) checks signatures with the production public key embedded
in the jar, `/com/crosswalkdata/license/license-public-key.der` (SHA-256
`1d29ff2ad69b76631f36055228fa9bd24f78461e523b74a9340692ac5666cbc0`, the same key PDI embeds). No system property or
environment variable changes it; the `crosswalk.license.publicKeyFile` property and `CROSSWALK_LICENSE_PUBLIC_KEY_FILE`
of earlier versions are no longer read. Code that must check licences signed with another key (an issuer, a staging
tool) passes it explicitly: `new LicenseVerifier(PublicKey)` or `new LicenseVerifier(PublicKey, TrustedKeys)`.

**Tests use a test-only key.** The build puts `license/src/test/dev-key` on the boot class path of test JVMs only
(surefire `argLine`, `license.test.key.argLine` in the root pom); the default verifier reads the test-only public key
there before the embedded one, so tests sign with the test-only private key in `license/src/test/resources`. No jar
carries it. Running a test from an IDE needs the same VM option: `-Xbootclasspath/a:<repo>/license/src/test/dev-key`.
`ShippedKeysTest` pins the embedded key's checksum and checks that the old property and variable change nothing.

**Messages name the product and its tools.** By default they are PDI's (`./license.sh`, Spoon). A host names its own
with `-Dcrosswalk.license.product.name`, `-Dcrosswalk.license.cli.name` (and `.windowsName`, `activationWindow`
and `afterEnd`), or `ProductTexts.set(...)` from code. Helix uses
`ProductTexts.set("Helix", "helix-license.sh", null, "Administration > License in the console", "it is no longer licensed")`.

## Moving a PDI line to the library

1. Remove the `license` module; depend on `crosswalk-license` instead.
2. Imports: `org.pentaho.di.license` becomes `com.crosswalkdata.license`.
3. `license.sh` and `License.bat`: the jar is `lib/crosswalk-license-*.jar` and the class
   `com.crosswalkdata.license.cli.LicenseCli`. `LicenseScriptTest` checks the scripts with these two lines changed;
   run it against a PDI checkout with `-Dlicense.kettle.dir=<checkout>`.
4. The assembly copies the jar into `lib/` under its new name.

## Building

```
mvn install                                     # Java 17 or later
mvn install -Dlicense.kettle.dir=<PDI checkout> # also tests the license.sh of that checkout
```

Releases are made by hand, after review. Nothing is published from a branch.
