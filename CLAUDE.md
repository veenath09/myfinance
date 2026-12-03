# CLAUDE.md

Project instructions for Claude Code. The shared agent rules live in AGENTS.md and apply in full:

@AGENTS.md

Architecture and data flow: @ARCHITECTURE.md

## Claude-specific notes

- Start a task by reading the relevant rows of the AGENTS.md map rather than scanning the whole tree.
- For UI work, render with `./gradlew testDebugUnitTest --tests 'lk.myfinance.ScreenshotTest'` and open the PNGs in `app/build/screenshots/` with the Read tool before reporting.
- If Maven Central rate-limits dependency downloads (HTTP 429) in a cloud sandbox, retry or use a Gradle init script that adds a Maven Central mirror. Don't commit environment-specific build changes.
- If the user pastes real bank SMS, anonymise before writing them to any file, and tell them you did.
- Don't commit, push or open PRs unless asked. Never commit anything under `signing/`.
