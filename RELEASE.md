# Release

A release publishes `core`, `mallet`, and `annotator` to Maven Central, publishes `cli` to this repository's GitHub Packages registry, and attaches the `cli` zip and tar to a GitHub release. The Release workflow does all of it from one manual dispatch. Separately, every qualifying push to `main` publishes `-SNAPSHOT` builds of the three libraries.

## Cutting a release

Dispatch the Release workflow with three inputs:

- `release`, the version to ship, such as `0.3.0`.
- `next`, the version development moves to, without `-SNAPSHOT`, such as `0.4.0`.
- `dry_run`, which defaults to false.

Dispatch the workflow from `main`. The `requireBranch` check in gradle-release defaults to `main` and fails the release on any other branch.

The workflow runs as five jobs. The `release` job builds and checks the release, commits it, tags it `v<release>`, and uploads the libraries to Central, which validates them. Only then does it push `main` and `v<release>` together, atomically. After the push, `central` makes the libraries live on Central while `github-packages` publishes `cli`. Once both succeed, `github-release` creates the GitHub release, and `site` then notifies the site repository. The release notes come from the matching section of `CHANGELOG.md`, which the build regenerates as part of the release commit. That commit also rewrites the release and snapshot coordinates in every tracked doc through `rewriteVersionReferences`, so a version written in a README is updated with each release.

Run a dry run first after any change to the release flow and after any bump of `nmcp`, because the workflow reads the deployment id from `nmcp`'s log output. A dry run goes as far as the upload, signing with the real key and validating on Central, then drops the deployment and pushes nothing. It also uploads the release notes and `cli` archives that `release` hands to `github-release` as run artifacts, which tests that half of the hand-off. It skips every job after `release`, so it does not exercise the push, the artifact download, or any publishing step.

## When a release fails

When a job after the push fails, "Re-run failed jobs" reruns that job and the jobs that depend on it. A job that already succeeded keeps its result, so no publish runs twice, and the rerun reuses the outputs and run artifacts from `release`. When `release` fails, dispatch the workflow again instead.

| Failed at                                                                                         | `origin`               | Central              | Next step                                                                                        |
| ------------------------------------------------------------------------------------------------- | ---------------------- | -------------------- | ------------------------------------------------------------------------------------------------ |
| The build, the release notes, the `cli` archives, the Central upload, or the release files upload | Untouched              | Dropped by the job   | Fix the cause and dispatch again.                                                                |
| The push                                                                                          | Untouched              | Dropped by the job   | Fix the cause, usually a merge to `main` during the run, and dispatch again.                     |
| Any job after `release`                                                                           | Commits and tag pushed | `VALIDATED` or later | Fix any cause outside the workflow, such as credentials or an outage, then "Re-run failed jobs". |

A push can reach `origin` and still report a failure. When the job finds the tag it created there, it treats the push as successful and the release continues. When `origin` has no `v<release>`, or has one this run did not create, the atomic push landed nothing and the job drops the deployment. If the job cannot tell which, because `git ls-remote` itself failed, it keeps the deployment and names it in the error. When `v<release>` turns out to be absent, drop the deployment in the Portal and dispatch again.

The job makes one attempt to drop a deployment. Central refuses to drop one that is still validating, which is the state a deployment is left in when the upload failed because validation timed out. The drop step then fails and names the deployment, which you drop in the Portal once validation finishes. If the upload step fails without a deployment id in its log, the job has nothing to drop, so check the Portal for a deployment before dispatching again.

If `github-packages` fails partway through its upload, delete the partial `cli` version from GitHub Packages before re-running, because GitHub Packages does not overwrite a release version.

A publish can also land and still report a failure. A rerun of that job then fails every time, because Central does not publish a deployment twice and GitHub Packages refuses the existing version, so `github-release` and `site` never run. Confirm in the Portal that the deployment is `PUBLISHING` or `PUBLISHED` and in GitHub Packages that `cli` `<release>` is complete, then finish the release by hand from a clone with the tags fetched, where `RUN_ID` is the failed run's id:

```bash
RELEASE=0.3.0
RUN_ID=1234567890
gh run download "$RUN_ID" --name release-files
gh release create "v$RELEASE" --verify-tag --title "v$RELEASE" --notes-file release-notes.md \
  "cli/build/distributions/crf-$RELEASE.zip" "cli/build/distributions/crf-$RELEASE.tar"
```

If the GitHub release already exists, skip that step. Then notify the site repository, where `SITE_REPOSITORY` is the value of the `SITE_REPO_NAME` secret:

```bash
SITE_REPOSITORY=owner/repository
gh api "repos/$SITE_REPOSITORY/dispatches" \
  -f event_type=library-release \
  -f "client_payload[version]=v$RELEASE" \
  -f "client_payload[sha]=$(git rev-parse "v$RELEASE^{commit}")"
```

## Publishing locally

The Gradle tasks read their credentials from Gradle properties, set in `~/.gradle/gradle.properties` or as `ORG_GRADLE_PROJECT_<name>` environment variables:

- Central: `centralPortalUsername` and `centralPortalPassword`.
- Signing: `signingInMemoryKey` and `signingInMemoryKeyPassword`. Without them, a release version signs with the local `gpg` key.
- GitHub Packages: `githubActor` and `githubToken`, a classic personal access token with `write:packages`.

A library release uploaded with `./gradlew publishAggregationToCentralPortal` stops at `VALIDATED`, to be published or dropped in the Portal.

## Setup

The workflows read these secrets:

| Secret                    | Level        | Value                                                               |
| ------------------------- | ------------ | ------------------------------------------------------------------- |
| `SONATYPE_USERNAME`       | Repository   | The Central Portal user token's username.                           |
| `SONATYPE_PASSWORD`       | Repository   | The Central Portal user token's password.                           |
| `SITE_REPO_NAME`          | Repository   | The site repository, as `owner/repository`.                         |
| `SITE_REPO_TOKEN`         | Repository   | A token that can send a repository dispatch to the site repository. |
| `GPG_PRIVATE_KEY`         | Organization | The ASCII-armored private key text, not a base64 encoding of it.    |
| `GPG_PASSPHRASE`          | Organization | The signing key's passphrase.                                       |
| `RELEASE_APP_CLIENT_ID`   | Organization | The release GitHub App's Client ID, which begins with `Iv`.         |
| `RELEASE_APP_PRIVATE_KEY` | Organization | The PEM text of a private key generated on the App's page.          |

The workflow pushes to `main` and creates the tag as the organization's release GitHub App, which [coordinatekit-foundation's `RELEASE.md`](https://github.com/coordinatekit/coordinatekit-foundation/blob/main/RELEASE.md#one-time-setup) describes how to create. This repository needs the App's installation to include `crf`, and the App listed as a bypass actor on both the `main` and `release-tags` rulesets.

## Consuming snapshots

A build that tracks unreleased work adds the Central Portal's snapshot repository and depends on a `-SNAPSHOT` version:

```groovy
repositories {
    maven { url = "https://central.sonatype.com/repository/maven-snapshots/" }
}

dependencies {
    implementation "org.coordinatekit.crf:core:0.3.0-SNAPSHOT"
}
```
