# Handoff

Maintained by ATLVSCW.

This folder is the running record for Sliver Game Panel: how work is done on it,
what has been decided, what is finished, and what has already been tried and
should not be tried again. Anyone picking up the project should read this folder
first.

## Files

1. `README.md`: this file. Workflow and ground rules.
2. `decisions.md`: what was agreed to, and what was turned down.
3. `done.md`: finished work, newest first.
4. `do-not-retry.md`: approaches that failed or were rejected, so they are not repeated.
5. `todo.md`: what to work on next. A new coding session starts here.

Product details live elsewhere in the repo:

1. `CONTEXT.md`: terms and definitions.
2. `docs/adr/`: architecture decision records.
3. `LICENSE.md`: PolyForm Noncommercial 1.0.0.

## Workflow

1. Code is edited and committed, then pushed to `main` on GitHub.
2. Nothing is pushed without asking the maintainer first. This covers code, docs, and handoff changes. Ask with the repo name, for example: "Push this to Sliver-Game-Panel?" Any plain yes, such as "yes" or "push", is the go-ahead.
3. Builds run on GitHub Actions only, never on their own.
4. A build or release is started only on the maintainer's direct say-so.
5. Pushing code, docs, or handoff changes never starts a build.

## Release lines

There are two release lines. Both are built by the same workflow
(`.github/workflows/build-release.yml`) and signed with the same key, so either
one installs over the other.

1. **Test builds**: marked as a pre-release on GitHub. Titled "Build 1", "Build 2",
   and so on (tags `build-1`, `build-2`). Used to try changes before an official release.
2. **Official releases**: a normal GitHub release, marked as latest. Titled
   "Official Release 1", "Official Release 2", and so on (tags `official-1`, `official-2`).

Each line counts up on its own. The workflow finds the highest existing number
for that line and adds one.

### Starting a build

From the repo page: Actions, then "Build and Release", then "Run workflow".
Pick the release line (test or official).

From the command line:

```
gh workflow run build-release.yml -f channel=test
gh workflow run build-release.yml -f channel=official
```

## Signing

The release key is stored in the repo's GitHub Secrets only:
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
The key file and passwords are never committed.

## Ground rules

1. This repo may become public. Write everything here as if the public will read it.
2. No personal information in the repo, the handoff, or commit messages.
3. Commits are authored as ATLVSCW.
4. Keep this project separate from other repos. No shared code or shared handoff.
5. Problems found in testing go to the top of the to-do list and are fixed before new features.
