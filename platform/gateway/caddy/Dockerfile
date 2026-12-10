FROM caddy:2.11.9-builder@sha256:debf8261e1329521375b2b780e854f0fd0f34d47d866df1cd31647f21b139257 AS builder

# golang.org/x/net: Caddy 2.11.9 asks for v0.60.0 (CVE-2026-78661, CVE-2026-97044,
# CVE-2026-97047). The replace pins the version, so remove it once Caddy itself requires
# v0.64.0 or later.
RUN xcaddy build \
    --with github.com/caddy-dns/cloudflare@v0.2.4 \
    --with github.com/mholt/caddy-ratelimit=github.com/mholt/caddy-ratelimit@16aecbbcb8ca07dc1c671e263379606ff9493c55 \
    --with github.com/corazawaf/coraza-caddy/v2@v2.6.2 \
    --replace golang.org/x/net=golang.org/x/net@v0.64.0

FROM caddy:2.11.9-alpine@sha256:003a97808e781aa9f7e75cc2f43d34d461099031faf5e20faefb9f61126836f0 AS runtime
# Security patches released after the base image
RUN apk --no-cache upgrade
COPY --from=builder /usr/bin/caddy /usr/bin/caddy
