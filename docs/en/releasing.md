# Versions and releases

`0.1.0-rc.5` is published to Maven Central with 29 libraries and the BOM. There is no stable release yet. Development builds default to `0.1.0-SNAPSHOT`.

For changes to the APIs, migration steps, and output verification, see the [RC5 release notes](releases/0.1.0-rc.5.md). The release workflow includes `docs/releases/<version>.md` in the corresponding GitHub Release.

| Task | Read |
| --- | --- |
| Choose published or development artifacts | [Current status](current-status.md) |
| Verify local artifacts and Maven consumption | [Local verification](#local-verification) · [Signing and reviewable bundles](#signing-and-reviewable-bundles) |
| Publish a new version | [Pre-release checks](#pre-release-checks) · [Manual GitHub Actions publication](#manual-github-actions-publication) |
| Inspect completed publications | [Published candidate record](#published-candidate-record) |

## Published candidate record

The [RC5 GitHub Release](https://github.com/mirakyux/export4j/releases/tag/v0.1.0-rc.5) points to build commit `d1fbb25e96272c0c28729405801b52645f6cdba0`. The [release run](https://github.com/mirakyux/export4j/actions/runs/47019311853) verified 147 signed artifacts from Maven Central. Isolated consumers resolved 29 libraries and the BOM through Gradle metadata and POM-only resolution. [Artifact report](https://github.com/mirakyux/export4j/releases/download/v0.1.0-rc.5/publication-report.json) · [Consumer report](https://github.com/mirakyux/export4j/releases/download/v0.1.0-rc.5/consumer-report.json)

`0.1.0-rc.4` was published on November 30, 2026 (Beijing time). The [GitHub Release](https://github.com/mirakyux/export4j/releases/tag/v0.1.0-rc.4) tags build commit `7cff2294ed4b113dd725c917fbdaccb4bfce1dea`, which passed [Windows, Linux, macOS, and test-signing CI](https://github.com/mirakyux/export4j/actions/runs/46369405458).

The [release run](https://github.com/mirakyux/export4j/actions/runs/46369441984) verified 147 signed artifacts from Maven Central. Isolated consumers using Gradle metadata and POM-only resolution both resolved the 29 libraries and the BOM and generated sample documents. The SHA-256 of `maven-central-bundle.zip` is `bd22f979ef6b608e73d47f8387363ed6fbe1866d6ea33adf64eaff9d811eb3b9`. [Remote artifact report](https://github.com/mirakyux/export4j/releases/download/v0.1.0-rc.4/publication-report.json) · [Remote consumer report](https://github.com/mirakyux/export4j/releases/download/v0.1.0-rc.4/consumer-report.json)

The `release` job in the original `0.1.0-rc.3` [publication run](https://github.com/mirakyux/export4j/actions/runs/43349185087) succeeded for build commit `7a912d9d6c4737578ad11d5c9bd4339dae0f9adf`. Maven Central provides all 16 libraries and the BOM at this version. All 82 remote artifacts matched the signed batch and passed signature checks. Both Gradle-metadata and POM-only remote isolated consumption passed. Byte/signature evidence is in `publication-report.json`; consumption is separately recorded in `consumer-report.json`.

The original `github-release` job failed because it resolved the artifact directory incorrectly. A separate [GitHub publication recovery run](https://github.com/mirakyux/export4j/actions/runs/43353332394) reused the same verified artifacts and created the [GitHub Release](https://github.com/mirakyux/export4j/releases/tag/v0.1.0-rc.3) on 2026-11-13 (Beijing time), with its tag pointing to the original build commit. Recovery did not upload to Central again. An RC does not imply stable APIs or a production SLA.

The published `maven-central-bundle.zip` has SHA-256 `53017f437ca2898f9ef17a2ea9a4df60f718ba92388ab2980b65a773af1d04ee`; the remote `publication-report.json` has SHA-256 `718926b477e721bfb38a87e9601ef76353002c55725e849e60f970455f1d74e1`.

The `0.1.0-rc.2` [release workflow](https://github.com/mirakyux/export4j/actions/runs/42262570964) completed successfully, including `release` and `github-release`. The [GitHub Release](https://github.com/mirakyux/export4j/releases/tag/v0.1.0-rc.2) was published on November 7, 2026 (Beijing time), with its tag pointing to build commit `88d2bcd81011b1b16c9461f75fb22df247dd422f`. Maven Central provides all 16 libraries and the BOM at this version. That run records building, signing, upload, and isolated remote consumption. An RC does not imply stable APIs or a production SLA.

## Manual GitHub Actions publication

[Release to Maven Central](../../.github/workflows/release.yml) accepts only `workflow_dispatch`. In **Actions → Release to Maven Central → Run workflow**, select the branch and enter a new unpublished version (`<new-version>`). Running it builds the selected branch's current commit and automatically publishes to Central, then creates a GitHub Release after remote verification. Ordinary pushes, PRs, and tags do not trigger publication. The workflow must exist on the default branch for the manual entry to appear; see [GitHub documentation](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow).

Before first use, configure **Settings → Secrets and variables → Actions**:

| Type | Name | Value |
| --- | --- | --- |
| Secret | `EXPORT4J_SIGNING_KEY` | Complete ASCII-armored PGP private key, including BEGIN/END lines and actual newlines |
| Secret | `EXPORT4J_SIGNING_PASSWORD` | Key password; omit only for an unprotected key |
| Secret | `CENTRAL_TOKEN_USERNAME` | Username returned by Central Portal's Generate User Token |
| Secret | `CENTRAL_TOKEN_PASSWORD` | Password returned by the same Central user token |
| Variable or Secret | `EXPORT4J_SIGNING_FINGERPRINT` | Complete uppercase public-key fingerprint; Variable takes precedence if both exist |

Central uses a Portal user token, not a website password or GitHub token. See the [official authentication API](https://central.sonatype.org/publish/publish-portal-api/#authentication-authorization).

GitHub Releases use the workflow-provided `GITHUB_TOKEN`, requiring no separate PAT/Secret. Build/Central jobs retain repository read-only permissions. Only the separate [GitHub publication workflow](../../.github/workflows/github-release.yml) receives `contents: write` and `actions: read`; it reads public artifacts retained by the specified original publication run and does not execute project source.

Export a private key on your own machine into a controlled file outside the repository, then enter its complete contents as a Secret. Do not paste it into chat, commits, or logs. Replace these placeholders:

```text
gpg --armor --output <private-key-outside-repository.asc> --export-secret-keys <full-fingerprint>
```

Publish the public key to a Central-supported keyserver beforehand. The workflow checks private/public fingerprints and keyserver retrieval so that a missing key is discovered before upload.

The workflow:

1. Validates an explicit non-SNAPSHOT version, rejecting temporary verification versions, any existing same-version Central module, and existing `v<version>` tags. Records the commit and build inputs.
2. Builds, tests, checks APIs, generates examples, and signs in memory using Java 21, Node.js 24, and the Wrapper, without exporting CI private-key files.
3. Audits this build's SBOM and independently verifies 147 artifacts for the current 29 libraries and BOM, signatures, licenses, versions, and tamper rejection; creates an upload ZIP. The exact module set comes from Gradle settings.
4. Resolves those signed artifacts in a fresh consumer, compares all 29 JAR SHA-256 hashes, generates math and configured-once samples, checks production structures/dual rendering, and verifies capability sample CMS signatures and tamper rejection.
5. Uploads once through the official API in `AUTOMATIC` mode and waits for `PUBLISHED`. This step publicly publishes the version.
6. Downloads exact bytes, signatures, and checksums from Central, verifies signatures/SBOM, and compiles, generates, and inspects output with a fresh Central-only consumer.
7. Uses a separate job to recheck commit, version, package SHA-256, and remote results, then creates `v<version>` and a GitHub Release at the exact build commit. Attaches the signed Maven bundle, public key, SBOM, and reports, and generates commit notes. Suffixed RC/beta versions are prereleases; stable versions become Latest.

The same build inputs are checked before and after upload, with one publication at a time. Private keys enter only signing steps; Central tokens enter only upload/query steps. Artifacts contain public ZIPs, keys, SBOMs, deployment IDs, reports, and sample contact sheets, never private keys or tokens.

Central publication has a 30-minute deadline, followed by up to 10 minutes for public repository distribution. Downloads alone retry temporary absence, network failures, rate limits, and server errors within a shared deadline. After upload failure/timeout, first inspect Portal using the retained deployment ID: a failed request does not prove nonreceipt. The workflow does not automatically reupload or delete deployments. If publication completed but later verification failed, retain evidence and use a new version for fixes; do not overwrite the published version.

### Recover only GitHub Release

A GitHub Release failure does not roll back Central. If the original publication run's `release` job succeeded and its unique, unexpired `maven-central-release-<version>` artifact contains the complete signed bundle, SBOM, and remote publication/both consumer reports, run the separate [Complete verified GitHub Release](../../.github/workflows/github-release.yml) workflow. The original run need not have succeeded overall; recovery depends on its `release` job and evidence for that same batch.

In **Actions → Complete verified GitHub Release → Run workflow**, select a branch containing the recovery workflow and enter both inputs:

| Input | Value | RC3 example |
| --- | --- | --- |
| `source_run_id` | Original `Release to Maven Central` run ID, not a recovery run ID | `43349185087` |
| `version` | Central version already published and verified by that run | `0.1.0-rc.3` |

With GitHub CLI authenticated, the same recovery can be started from the repository directory:

```text
gh workflow run github-release.yml -f source_run_id=43349185087 -f version=0.1.0-rc.3
```

Recovery reuses the original artifact without rebuilding, signing again, or uploading to Central; no Central token or signing private key is needed. GitHub writes use the workflow-provided `GITHUB_TOKEN`. The workflow checks the source run and `release` job's commit, artifact identity, version, bundle/SBOM hashes, remote verification, and both consumer results before creating the tag and GitHub Release at the original build commit. The recovery workflow's branch commit is not the artifact build commit.

Creating a tag or Release for a historical build commit with the workflow token can return HTTP 403 when workflow-file differences affect GitHub's permission checks; inspect the failing request. During RC3 recovery, an existing authorized Git identity first pushed a lightweight tag at the original build SHA, but the old script still received 403 from `POST /releases` when it explicitly supplied that SHA through `--target`. Creating the tag alone was therefore insufficient. The current implementation strictly checks that the lightweight tag points to the original SHA, then creates the Release with `--verify-tag` and without the redundant `--target`; this completion path succeeded in the recovery run recorded above.

If the tag is absent and API tag creation is denied, an existing authorized Git identity with tag-push access can create the exact lightweight tag first. Check any existing tag instead of overwriting it. Completion uses that verified tag and the existing workflow token, without a new PAT or expanded workflow permissions. Confirm the actual run and Release results; this is not a general fix for every HTTP 403.

Do not rerun Central upload or the entire original publication flow to complete GitHub Release. Stop if the original job did not succeed, the artifact is missing/expired/ambiguous, or verification fails; do not replace the original batch with rebuilt artifacts. Existing tags must point exactly at the original build commit. The workflow refuses to overwrite Releases or incorrect tags. Inspect and resolve any draft left by an interrupted asset upload before retrying.

Automation saves rendering contact sheets, but publishers still perform relevant visual/reader acceptance. The workflow does not include manual Word edit/save or built-in veraPDF; PDF/A compliance needs separate pre-release evidence.

Changes to math and the configured-once entry also need their independent output checks from the [verification matrix (Chinese)](../../.agents/skills/develop-export4j/references/verification.md). The current release workflow generates these samples in the complete-module consumer, but does not automatically run `verify_math.py`, `verify_easy_export.py`, or the starter-only consumer script. Generation alone does not establish single-dependency assembly, complete formula-output verification, or page-by-page visual acceptance.

## Local verification

~~~powershell
.\gradlew.bat build sbom publishLocalBundle :examples:production :examples:capabilities
powershell -File scripts/verify_local_consumer.ps1
python scripts/verify_production.py
python scripts/verify_capabilities.py
~~~

`publishLocalBundle` publishes 29 libraries and the BOM into `build/repository`, without remote services or the user's Maven repository; the first build can still download pinned dependencies. Libraries include sources, Javadoc, POMs, Gradle metadata, and licenses. SNAPSHOT artifacts are timestamped; verification resolves actual filenames through `maven-metadata.xml`.

`sbom` writes `build/reports/sbom.cdx.json`, a CycloneDX 1.6 runtime inventory with SHA-256 for 29 project libraries and 14 third-party Java artifacts. It records Apache-2.0, BSD-2-Clause, BSD-3-Clause, MIT, and JLaTeXMath's original GPL-2.0-or-later linking-exception name by coordinate. New coordinates fail the license allowlist until reviewed. The math binary includes corresponding JLaTeXMath sources/build POMs; distribution verification checks their hashes and bytes. See [dependencies](dependencies.md) for original terms and bundled-font licenses. Optional OpenType native classifiers are not transitive in production POMs; applications choose explicitly. See `third-party/native-artifacts.csv` for native payloads/licenses. Fonts, JDK, testing, and build tools are separate inventories.

The independent `verification/consumer` project uses Maven coordinates and the BOM only, restricting project-group resolution to the isolated local repository, then compiles and generates PDF/DOCX/SVG/PNG/HTML/Markdown. `verify_local_consumer.ps1` uses an independent Gradle home, refreshes SNAPSHOTs, runs both Gradle-metadata and POM-only consumption, and records actual runtime JAR paths and SHA-256 inventories. `verify_maven_consumer.py` performs per-JAR comparison against the specified publication repository; the signing rehearsal `verify_signed_distribution.py` also invokes that check. Record local consumption, exact-byte comparison, signatures, and remote CI separately.

Root `check` includes `apiCheck`, using baselines extracted from published Central `0.1.0-rc.2` JARs. See [API compatibility (Chinese)](../api-compatibility.md) for comparison rules, per-library origins, and behavioral boundaries. Historical commit `cc132e7` passed remote Java 21 Windows/Linux/macOS builds and temporary-key signed distribution; see [phase 105 (Chinese)](../verification/phase-105-publication-and-compatibility.md#远端-ci-验收). Local phase-106 security/compatibility gates cannot inherit that historical CI result. Later RC2 publication/remote consumption use the actual workflow record above. Local repository checks do not replace upload or remote consumption.

Actual Windows Word/PDF editing, saving, reopening, and final-JAR reading are in [phase 107 (Chinese)](../verification/phase-107-windows-reader-compatibility.md). That historical build/consumer batch was not re-signed; phase-106 signature hashes belong only to that batch, and later RC2 signing/remote results are separate. Application acceptance introduces no Office/browser/printing runtime dependency and does not replace other platforms or releases.

Scripts use fresh consumer build directories to avoid outputs held open from prior runs. See [capability acceptance (Chinese)](../verification/phase-5-capabilities.md) for templates, controlled export, CFF, PDF security/archive/signature checks. Omitting external verifier arguments provides no archive-compliance or signature-verification conclusion.

## Versions and compatibility

Use [Semantic Versioning](https://semver.org/). While public APIs are unstable, use `0.x` and explicitly list incompatible changes in each release.

After `1.0.0`:

- Major versions change public APIs or declared contracts incompatibly.
- Minor versions add backward-compatible capabilities.
- Patch versions provide backward-compatible fixes.

Prereleases use `-alpha.N`, `-beta.N`, or `-rc.N`. Development versions must not appear as published stable versions. Never overwrite published artifacts.

Compatibility includes Java signatures, units, coordinates, closing behavior, errors, diagnostic codes, and declared format support. Layout fixes may change visuals and must document changes/baselines.

Project modules in a publication share one BOM-aligned version. Third-party versions are independent.

## Signing and reviewable bundles

`-Pexport4jVersion=<explicit-version>` overrides the project/BOM version; `-Pexport4jRepositoryDirectory=<local-directory>` selects an isolated repository. Defaults remain development SNAPSHOT and `build/repository`. The directory option does not configure a remote target. Consumers accept the same parameters and still restrict the project group locally by default.

`-Pexport4jSign=true` enables Gradle PGP signing with in-memory keys from `EXPORT4J_SIGNING_KEY` and optional `EXPORT4J_SIGNING_PASSWORD` in the external process environment. Never write keys, passwords, or tokens to Gradle properties, scripts, commits, or logs. Unsigned builds do not require keys; enabled signing without a key fails explicitly.

```powershell
.\gradlew.bat -Pexport4jVersion=<explicit-non-SNAPSHOT-version> -Pexport4jSign=true -Pexport4jRepositoryDirectory=<local-staging-directory> publishSignedBundle
python scripts/prepare_maven_bundle.py --repository <local-staging-directory> --version <same-version> --public-key <public-key-file> --output build/verification/distribution
```

Replace placeholders before running; Linux/macOS use `./gradlew`. Signed `publishSignedBundle` runs the published libraries’ `check` tasks, `apiCheck`, `publishLocalBundle`, and `sbom`, staging the current 29 libraries and BOM locally without Central. Complete POMs include project, SCM, maintainers, and license. Binaries, sources, Javadoc, POMs, and Gradle metadata all need valid signatures. The preparation script independently uses GnuPG to verify signatures and tamper rejection, compares actual JARs/SBOM, licenses, and coordinates, and produces a standard-layout ZIP plus MD5/SHA-1/SHA-256/SHA-512 checksums. Install GnuPG and prepare a verifiable public key first.

`scripts/verify_signed_distribution.py` rehearses the entire flow with temporary keys and a `0.0.0-verification...` version, then compiles and generates output through a separately copied consumer. Every resolved project JAR must have the same SHA-256 as the signed repository; matching coordinates/versions alone are insufficient. An input manifest binds production code, build/verification scripts, consumer sources, and resources, failing if they change during signing/consumption. This test identity is not a release identity. The script requires a fresh ignored directory; private keys exist only in temporary keyrings and signing environments and are cleaned afterward. Rehearsal bundles are reviewable and are not automatically uploaded.

Changes involving starter also run `scripts/verify_starter_consumer.ps1`, verifying a caller that declares one starter coordinate and no BOM through both Gradle metadata and POM-only routes. The complete-module consumer cannot substitute for this assembly check. Set `-Version` and `-RepositoryDirectory` to the same artifact batch and choose a new `-OutputDirectory`. See [configured-once acceptance (Chinese)](../verification/easy-export.md) for corresponding checks and page-by-page output verification.

Record preparation, temporary/formal keys, ZIP creation, upload, and real remote consumption separately. Build CI rehearsals never upload; only the manual release workflow uses formal credentials to publish.

## Pre-release checks

1. Fix the release commit and confirm scope, worktree, and version.
2. Run configured builds/tests with the Wrapper in a clean environment.
3. Perform relevant structural, independent-tool, and visual checks; record environment/results.
4. Review API differences, incompatible behavior, and migration guidance.
5. Verify dependencies, resource licenses, NOTICEs, and SBOM. Run `python scripts/audit_dependencies.py --sbom <batch-SBOM-path> --output <audit-report-path>` against this exact SBOM, recording advisories/applicability; query failure is not a clean result.
6. Inspect binaries, sources, Javadoc, POM/BOM content, and scopes.
7. Resolve artifacts and run examples in a clean caller project.
8. Check README, release notes, security scope, and private reporting channels.
9. Confirm target, credentials, signatures, and checksums; publish only with authorization.

Maven Central is the current remote channel; namespace and credentials require actual configuration. Never place credentials/private keys in repositories, logs, or documentation.

## Release notes

Include version, date, main behavior changes, incompatibilities, dependency upgrades, known limits, and verification summary. Dates/support follow actual records.

Unfinished capabilities belong to future plans, not current features.

## Post-release verification

Resolve artifacts again from the target repository, check versions/dependencies/signatures/checksums, and run a minimal example.

Build success, upload success, and caller usability are separate results. Preserve failure evidence and follow target rules without overwriting an existing release.
