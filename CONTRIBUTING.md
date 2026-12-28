# Contributing

Bug reports, camera reports and ideas are welcome: [new issue](https://github.com/optibooth/optibooth/issues/new/choose). Vulnerabilities go through [SECURITY.md](SECURITY.md) instead.

**No photos of guests, please.** Neither in issues nor in pull requests, and no log that shows names, Wi-Fi passwords or working links.

## Pull requests

Optibooth is [not open source](LICENSING.md). You may fork the repository to propose a change here, and with a contribution you grant the project the rights listed under [Contributions](LICENSING.md#contributions). For anything bigger than a fix, please open an issue first, so that no work is wasted.

1. Set up the build: [docs/development.md](docs/development.md). Find your way: [docs/architecture.md](docs/architecture.md). The rules of the code base are in [AGENTS.md](AGENTS.md).
2. Keep one topic per pull request. Code, comments and commits are in English.
3. New texts need English **and** German, in `res/values` + `res/values-de` or `assets/web/i18n/`. No German? Say so in the pull request.
4. Run `./gradlew testDebugUnitTest lintDebug`.
5. Say what you tried on a real device and what you did not. Camera changes name the model.

Commit messages follow `type(scope): what changes`, e.g. `fix(camera): drop a touch focus left on the body when connecting`.

## A camera that is not supported yet

The most useful contribution. Start with [Add a camera](docs/cameras.md#add-a-camera); even the diagnostics alone help.
