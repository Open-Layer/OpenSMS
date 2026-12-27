# Deployment and Operations

OpenSMS is an Android app without a server component. It is distributed through Google Play and GitHub Releases, as described in [ADR 0013](adr/0013-distribution-and-signing.md) and [ADR 0032](adr/0032-signing-key-of-google-play.md). Version 1.0.0 is on Google Play since December 24, 2026. [Releases](releases.md) says how to sign and publish a version.

Before publishing deployment instructions, document and verify:

- Supported environments, prerequisites and resource requirements.
- Installation and configuration from a clean environment.
- Environment variables and secret management.
- Network exposure, authentication and service health checks.
- Persistent storage, backups and tested restoration.
- Upgrade, migration and rollback procedures.
- Troubleshooting and operational limitations.

Use documented, reproducible procedures. Do not commit real secrets, access production without authorization, or execute destructive operations without explicit approval.

Do not claim that a deployment method is supported until it has been implemented and verified.

## Website

The [website](../apps/website/README.md) is static, and GitHub Pages publishes it at `https://opensms.app`, as [ADR 0028](adr/0028-repository-layout-and-website-hosting.md) decided.

The [Website workflow](../.github/workflows/website.yml) checks, builds and publishes it when `apps/website/` or the workflow itself changes in `main`. A maintainer can also start it by hand, in the Actions tab of GitHub. To go back to a previous version, revert its commit.

It needs this configuration, only once and in this order:

1. In GitHub, **Settings > Pages**: the source is **GitHub Actions**, and the custom domain is `opensms.app`. Set the domain before the DNS, so that nobody else can use it in GitHub.
2. In Cloudflare, the DNS of `opensms.app`: a `CNAME` record with the name `@` and the target `open-layer.github.io`, without the name of the repository. Remove the other `A`, `AAAA` and `CNAME` records of `@`.
3. Keep that record as **DNS only** until GitHub has the certificate and lets you turn on **Enforce HTTPS**. It can take up to 24 hours.
4. If you turn on the proxy of Cloudflare after that, use the **Full (strict)** encryption mode. With **Flexible**, the pages redirect forever.

A domain can only be in one repository. To move the website to another one, publish it there first, remove the domain from the old repository, and add it to the new one at once. The `.app` domains only open over HTTPS, so the website is offline until GitHub has the new certificate.
