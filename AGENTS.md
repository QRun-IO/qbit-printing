# qbit-printing

Level: Installed by others

## Before editing

Read [README.md](README.md), [CONTRIBUTING.md](CONTRIBUTING.md) for setup and conventions on this branch.
For vulnerability reports, follow [SECURITY.md](SECURITY.md).

## Where to work

Start in `src/`. Check dependencies and build plugins in `pom.xml`.
Use `checkstyle/` for style rules.
Review `docs/` when changing public behavior or configuration.
Use test queues for print checks. Confirm that a retry cannot produce an unintended second print.

## Checks

Run `./mvnw verify` from the Maven project root.
Update `CHANGELOG.md` for user-visible changes.
Run `git diff --check` and report failed or skipped checks, including any missing prerequisites.

## Differences

Use the Maven wrapper in this branch so local Maven upgrades cannot change the build.
