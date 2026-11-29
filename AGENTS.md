# OpenSMS — Agent Instructions

## Organization Standards

Read and follow:

- https://github.com/Open-Layer/.github/blob/main/AGENTS.md
- https://github.com/Open-Layer/.github/blob/main/CONTRIBUTING.md

Report any inability to access these documents.

## Project Overview

OpenSMS aims to transform Android devices into
self-hosted SMS gateways accessible through a REST API.

## Proposed Scope

- Android SMS gateway.
- REST API integration.
- API authentication.
- Message queue.
- Message delivery status.
- Message history.
- Webhook notifications.

The proposed scope requires maintainer approval
before implementation.

## Project-Specific Requirements

- Protect phone numbers and message content.
- Prevent unauthorized SMS transmission.
- Consider rate limiting and abuse prevention.
- Prevent duplicate message transmission.
- Consider retries and idempotency.
- Respect Android permission and background
  execution restrictions.
- Never send real SMS messages during automated tests.

## Architecture

Pending approval.

Record decisions in docs/adr/.

## Current Status

The Android technology stack, API architecture,
connectivity model, persistence, licensing, and
distribution strategy remain pending.

Do not implement unapproved decisions.
