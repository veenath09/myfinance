# Releasing MyFinance

**Every release goes feature branch → `main` → `live`.** `live` is the release branch: what's on
`live` is what people install. There is no other way to publish.

```mermaid
flowchart LR
    B[feature branch] -->|PR · CI + review| M[main]
    M -->|PR main → live<br/>only main allowed| L[live]
    L --> W[Release workflow]
    W -->|version unchanged| X[nothing to do]
    W -->|new versionName| A{maintainer<br/>approves}
    A --> R[tests → signed APK → verify →<br/>tag vX.Y.Z on the live commit →<br/>GitHub Release]
```

| Branch | Purpose | Who can change it |
|---|---|---|
| `feature/…`, `fix/…`, `docs/…` | Work in progress | Anyone |
| `main` | Integrated, tested, next release being prepared | Pull requests only, CI must pass |
| `live` | Released code; every release is tagged here | Pull requests **from `main` only**, maintainer approval |

**What enforces it:**
- `CI` (`.github/workflows/ci.yml`) runs the tests on every PR and on pushes to `main` and `live`. Its `live-source` job fails any pull request into `live` that doesn't come from `main`.
- `Release` (`.github/workflows/release.yml`) runs on every push to `live`. It refuses to run if `live` contains commits that never went through `main`. It releases only when `versionName` is new, after the maintainer approves the `release` environment, and it creates the `v` tag itself on the `live` commit.
- The GitHub settings below (branch rulesets and the `release` environment) make those checks mandatory.
- `scripts/release.sh` builds and verifies a signed APK locally, to try on your phone before releasing. It **never publishes**.

## Shipping a release

1. **Prepare on `main`.** In a pull request into `main`:
   - bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`;
   - in `CHANGELOG.md`, rename `## [Unreleased]` to `## [X.Y.Z] - YYYY-MM-DD`, add a fresh empty `## [Unreleased]` above it, and update the links at the bottom.

   CI must pass. Merge it. Nothing is published yet.
2. **Optional:** pull `main` and run `scripts/release.sh` to build the signed APK and try it on your phone.
3. **Promote to `live`.** Open a pull request with base **`live`** and compare **`main`**, titled `Release vX.Y.Z`. The `live-source` and `test` checks must pass. Merge it with a **merge commit**; don't squash or rebase, or the "came through main" check fails.
4. **Approve.** The Release workflow starts on `live` and waits (Actions → the run → **Review deployments** → approve).
5. In about 10 minutes the release appears under **Releases** with:
   - `myfinance-vX.Y.Z.apk`
   - `myfinance-vX.Y.Z.apk.sha256`
   - notes copied from the changelog, plus the signing certificate fingerprint.
6. Install it on your phone (README → *Install on your phone*). It updates in place and keeps your data, because it's signed with the same key.

Merging into `live` without a version bump doesn't release anything. Changes collect on `main` under `[Unreleased]` until you're ready.

**Versions:** `0.MINOR.PATCH` until 1.0. PATCH for fixes, MINOR for features. A database schema change is always at least MINOR. `versionCode` always goes up by 1.

**Hotfix:** same path, just quick: `fix/...` branch with a PATCH bump → PR into `main` → PR `main` → `live`. Nothing goes to `live` directly.

**Bad release:** don't delete or reuse the tag. Fix forward with the next PATCH version through the same path. Mark the bad release as *pre-release* or edit its notes to warn people.

## One-time GitHub setup (maintainer)

These settings live in GitHub, not in the repo. Without them the flow is only a convention.

### 1. Create `live`
Push `live` once from the current `main` (`git push origin main:live`). From then on it only changes through pull requests.

### 2. Protect `main`
Settings → Rules → Rulesets → **New branch ruleset**, target `main`, enforcement **Active**:
- ✅ Restrict deletions · ✅ Block force pushes
- ✅ Require a pull request before merging (1 approval with collaborators; 0 if you work alone but still want PRs)
- ✅ Require status checks to pass → **`test`** · ✅ Require branches to be up to date

### 3. Protect `live`
Another branch ruleset, target `live`, enforcement **Active**:
- ✅ Restrict deletions · ✅ Block force pushes
- ✅ Require a pull request before merging. Under allowed merge methods, keep **Merge** only.
- ✅ Require status checks to pass → **`test`** and **`live-source`**
- Bypass list: none

### 4. Protect release tags
New **tag ruleset**, target `v*`: ✅ Restrict updates · ✅ Restrict deletions (tags can't be moved or removed).
Also ✅ Restrict creations if you can add *GitHub Actions* to the bypass list, since the release workflow creates the tag.
After your first release, check the tag was created; if the release step failed with a rules error, adjust the bypass list.

### 5. The `release` environment (holds the signing key)
Settings → Environments → **New environment** `release`:
- **Deployment branches and tags:** *Selected branches* → **`live`** only
- ✅ **Required reviewers:** you (the maintainer). Leave *Prevent self-review* off if you're the only maintainer.
- **Environment secrets:**

| Secret | Value |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | `base64 -w0 signing/release.jks` (macOS: `base64 -i signing/release.jks`) |
| `SIGNING_STORE_PASSWORD` | from `signing/keystore.properties` |
| `SIGNING_KEY_ALIAS` | `myfinance` |
| `SIGNING_KEY_PASSWORD` | from `signing/keystore.properties` |

Only jobs in this environment can read the secrets, and those jobs only run from `live` after you approve. The key is
written to the runner for the build and deleted straight after.

> Keep your own offline backup of `signing/` (password manager or encrypted drive). If the key is lost, no future
> update can install over existing installs; people would have to uninstall and lose their data.

### 6. Actions permissions
Settings → Actions → General → Workflow permissions: **Read and write** (the release job creates the tag and the release).

## Checking a release

Anyone can confirm an APK is genuine:

```bash
sha256sum -c myfinance-vX.Y.Z.apk.sha256
apksigner verify --print-certs myfinance-vX.Y.Z.apk   # certificate SHA-256 must match the release notes
```

The certificate fingerprint is identical for every release. If it ever changes, don't install it.
