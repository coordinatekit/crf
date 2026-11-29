# Release

A release publishes `core`, `mallet`, and `annotator` to Maven Central, publishes `cli` to this repository's GitHub Packages registry, and attaches the `cli` zip and tar to a GitHub release. The Release workflow does all of it from one manual dispatch. Separately, every qualifying push to `main` publishes `-SNAPSHOT` builds of the three libraries.

## Cutting a release

Dispatch the Release workflow with three inputs:

- `release`, the version to ship, such as `0.3.0`.
- `next`, the version development moves to, without `-SNAPSHOT`, such as `0.4.0`.
- `dry_run`, which defaults to false.

The workflow builds and checks the release, commits it, tags it `v<release>`, and uploads the libraries to Central, which validates them. Only then does it push the commits and the tag to `main`, make the libraries live on Central, publish `cli`, create the GitHub release, and notify the site repository. The release notes come from the matching section of `CHANGELOG.md`, which the build regenerates as part of the release commit.

Run a dry run first after any change to the release flow and after any bump of `nmcp`, because the workflow reads the deployment id from `nmcp`'s log output. A dry run goes as far as the upload, signing with the real key and validating on Central, then drops the deployment and pushes nothing. It does not exercise the push, the `cli` publish, or the site dispatch.

## When a release fails

"Re-run failed jobs" does not work for this workflow. Either dispatch it again or finish the remaining steps by hand, depending on how far it got:

| Failed at                                                       | `origin`               | Central               | Next step                                                                         |
| --------------------------------------------------------------- | ---------------------- | --------------------- | --------------------------------------------------------------------------------- |
| The build, the release notes, the `cli` archives, or the upload | Untouched              | Possibly a deployment | Drop any deployment in the Portal, fix the cause, and dispatch again.             |
| The push                                                        | Untouched              | Dropped by the job    | Fix the cause, usually a merge to `main` during the run, and dispatch again.      |
| Publishing the deployment                                       | Commits and tag pushed | `VALIDATED`           | Publish the deployment from the Portal, then finish all three post-publish steps. |
| A post-publish step                                             | Commits and tag pushed | Live                  | Finish that step and the ones after it.                                           |

If the push fails and the job cannot confirm that the tag is absent from `origin`, it keeps the deployment and names it in the error.

### Finishing the post-publish steps

The post-publish steps run in order, and a failure skips the rest. Finish them by hand in the same order, from a clone checked out at the release tag:

```bash
RELEASE=0.3.0
git fetch origin --tags
git checkout "v$RELEASE"
```

Publish `cli` with the credentials described under [Publishing locally](#publishing-locally). GitHub Packages does not overwrite a release version, so delete any `cli` version a failed run left behind first.

```bash
./gradlew :cli:publishGitHubPackagesPublicationToGitHubPackagesRepository
```

Create the GitHub release from rebuilt archives and notes:

```bash
./gradlew :cli:distZip :cli:distTar
ESCAPED=$(echo "$RELEASE" | sed 's/\./\\./g')
awk "/^## \[${ESCAPED}\]/{flag=1;next}/^## /{flag=0}flag" CHANGELOG.md \
  | grep -v '^\[[^]]*\]: ' > release-notes.md
gh release create "v$RELEASE" --verify-tag --title "v$RELEASE" --notes-file release-notes.md \
  "cli/build/distributions/crf-$RELEASE.zip" "cli/build/distributions/crf-$RELEASE.tar"
```

If the failed run already created the release, edit it instead:

```bash
gh release edit "v$RELEASE" --draft=false --notes-file release-notes.md
gh release upload "v$RELEASE" --clobber \
  "cli/build/distributions/crf-$RELEASE.zip" "cli/build/distributions/crf-$RELEASE.tar"
```

Notify the site repository, where `SITE_REPOSITORY` is the value of the `SITE_REPO_NAME` secret:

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
