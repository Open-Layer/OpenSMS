# 0029 — New repository of the project

- Status: Accepted
- Date: 2026-12-24
- Related issue: none. The maintainer decided it directly.

## Context

The first repository had 32 pull requests between the standard structure and the present state of the project. The maintainer wanted a shorter history before the first release.

## Decision

- The first repository is now [OpenSMS-legacy](https://github.com/Open-Layer/OpenSMS-legacy). It is public and archived, so it can be read but not changed.
- `Open-Layer/OpenSMS` is a new repository. It has the same first three pull requests, and the fourth one adds the whole project as it was in the commit `86daf05` of OpenSMS-legacy.
- The issues stay in OpenSMS-legacy, also the open ones. The ADRs link to them there.
- `opensms.app` is published from the new repository.

## Consequences

- The numbers of the issues and pull requests start again. A number before this ADR, such as `#48`, is of OpenSMS-legacy, except the pull requests 1 to 3, which are the same in both.
- The pending work has no open issues in the new repository. Each one is created again when it is needed.
- To know why a line changed before December 24, 2026, look for it in OpenSMS-legacy.
- GitHub does not redirect the old addresses, because a new repository uses the same name.

## Supersedes / Superseded by

None.
