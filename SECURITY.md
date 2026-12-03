# Reporting a security issue

Please do not open a public issue or pull request for a security problem. A public report is
visible to everyone, including before there is a fix.

Report it privately instead, either way:

- **GitHub**, on this repository: **Security** then **Report a vulnerability**. This goes to the
  maintainers only, and keeps the discussion and the fix in one place.
- **Email** [support@useanvil.com](mailto:support@useanvil.com) with `security` in the subject, if
  you would rather not use GitHub.

Please include what you can: the version of `com.useanvil:java-anvil`, what an attacker can do,
and the smallest piece of code or input that shows it. A proof of concept is welcome but not
required.

## What is in scope

This repository is the Java client library. Reports about the client itself belong here: how it
builds requests, handles credentials, parses responses, or writes files.

A problem in the Anvil API or in [app.useanvil.com](https://app.useanvil.com) is not in this
repository. Send those to [support@useanvil.com](mailto:support@useanvil.com) so they reach the
team that runs the service.

## Which versions get fixes

The latest published release. Until java-anvil reaches 1.0, fixes go out in the next release
rather than as patches to older ones.
