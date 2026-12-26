# qbit-printing

Level: Installed by others

## Before editing

Read [README.md](README.md), [CONTRIBUTING.md](CONTRIBUTING.md) for setup and conventions on this branch.
For vulnerability reports, follow [SECURITY.md](SECURITY.md).

## Where to work

Key files and directories include `src/`, `pom.xml`, `package.json`, `checkstyle/`.
Use test queues for print checks. Confirm that a retry cannot produce an unintended second print.

## Checks

Run `./mvnw verify` from the Maven project root.
Update `CHANGELOG.md` for user-visible changes.
Run `git diff --check` and report failed or skipped checks, including any missing prerequisites.

## Differences

Use the Maven wrapper in this branch so local Maven upgrades cannot change the build.
