# Identity Service

Owns everything about a user: their login account and tokens, and their personal details and delivery addresses. It is the only service that can create tokens; all other services verify them with its public key.

**Gateway prefix:** `/api/identity-service/`, covering `/auth` (registration, login, sessions, password reset, email verification) and `/users` (the user's details, addresses, admin user management)

## Service tokens

A service that calls another service on its own (with no user to forward) gets a token from `POST /auth/service-token` (OAuth2 client credentials). The token is valid for 5 minutes and has no roles, so it is refused on user endpoints. An endpoint accepts it only if it allows the scope, e.g. `hasAuthority("SCOPE_users:read")`.

Register a calling service in `application.yml`:

```yaml
security:
  service-clients:
    clients:
      dispatch-service:
        secret-hash: ${DISPATCH_SERVICE_SECRET_HASH}
        scopes: users:read
```

Make a secret and its hash. The secret goes in the caller's config, the hash here:

```sh
openssl rand -base64 32
htpasswd -bnBC 10 "" '<secret>' | tr -d ':\n'
```

Scopes are named `resource:action`. Each service lists in its README the scopes its endpoints accept.
