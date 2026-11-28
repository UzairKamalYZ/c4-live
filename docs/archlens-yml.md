# `archlens.yml`: drift rules per repository

ArchLens evaluates drift rules on every fresh model. It reads an optional `archlens.yml` (also `archlens.yaml`,
`.archlens.yml`) from the repository root at the analysed commit. Without one, the defaults below apply.
Rules are deterministic code that runs on the C4 graph and the import graph; the LLM is never involved.

Mistakes in the file never fail an analysis. Each one appears as a low-severity `archlens-config` finding that says
what to fix.

## Built-in rules

| Rule id | Default severity | What it flags |
|---|---|---|
| `domain-independence` | high | A domain package imports an adapter/infrastructure package or a framework (`frameworks`) |
| `no-cycles` | medium | Import cycles between build modules and/or packages (`scope: modules \| packages \| both`) |
| `no-shared-database` | high | One database used by two or more containers (from the model; falls back to config files) |
| `adapters-depend-on-ports` | medium | A port or application package imports an adapter package (the dependency must point the other way) |

Layers are recognised by package segment names; the deepest matching segment wins
(`com.acme.order.domain` → domain, `com.acme.order.adapter.out.db` → adapter).

## Full example

```yaml
version: 1

layers:                       # replaces the default list for each layer you set
  domain: [domain, model, core]
  application: [application, usecase]
  ports: [port, ports, spi]
  adapters: [adapter, adapters, infrastructure, infra, persistence, web, rest, api, controller, messaging, client, gateway]

frameworks:                   # package prefixes the domain must not import
  - org.springframework
  - jakarta.persistence
  - com.fasterxml.jackson

rules:
  domain-independence: { severity: high }
  no-cycles: { severity: medium, scope: both }
  no-shared-database: true    # true / false toggles; or { enabled: false }
  adapters-depend-on-ports: { severity: low }

forbidden:                    # your own rules, on package imports (internal and third-party)
  - id: contexts-talk-via-events
    from: "com.acme.order.."
    to: "com.acme.inventory.."
    severity: high
    reason: "Bounded contexts communicate through events, not direct calls"
  - from: "..domain.."
    to: "org.hibernate.."

ignore:                       # suppress known/accepted findings
  - rule: no-cycles
    from: "com.acme.legacy.."
  - rule: domain-independence
    to: "jakarta.persistence"   # we accept JPA annotations on entities
```

Patterns use ArchUnit syntax: `..` matches any number of package segments, `*` matches part of one segment.
`com.acme.order..` matches `com.acme.order` and everything below it; `..domain..` matches any package with a
`domain` segment. In `ignore`, a field that is left out matches everything.

## When the rules are evaluated

- On every new commit. With the GitHub webhook, a push to the default branch triggers this.
- Violations are stored with the commit's model. Re-analysing an unchanged commit reuses them, which is
  consistent because `archlens.yml` is part of the commit.
- To re-evaluate a commit after changing ArchLens itself, use **Re-analyse even if this commit was analysed before**
  (`"force": true`).
- New and resolved violations show up in the History diff.

## Webhook setup

1. Set `ARCHLENS_WEBHOOK_SECRET` (and optionally `ARCHLENS_TOKEN_ENCRYPTION_KEY`, see below) and restart ArchLens.
2. In the GitHub repository go to **Settings → Webhooks → Add webhook** and set:
   - Payload URL: `https://<your-archlens>/api/webhooks/github`
   - Content type: `application/json`
   - Secret: the same value as `ARCHLENS_WEBHOOK_SECRET`
   - Events: *Just the push event*
3. GitHub sends a `ping`, which ArchLens answers with `pong`. Each push to the default branch then starts an analysis.

How deliveries are handled:
- The signature (`X-Hub-Signature-256`, HMAC-SHA256) is checked in constant time. A bad signature returns 401.
- Without a configured secret, every delivery returns 503.
- Pushes to other branches and branch deletions are acknowledged and ignored.

Private repositories: when a user starts an analysis with a token and `ARCHLENS_TOKEN_ENCRYPTION_KEY` is set
(32 random bytes, base64: `openssl rand -base64 32`), the token is stored AES-256-GCM-encrypted for that repository.
Webhook re-analyses use it. Without the key, tokens are never stored, and webhooks use `ARCHLENS_GITHUB_TOKEN` only.
