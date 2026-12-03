# PHP / Oracle school deployment — migration foundation (not release-ready)

Based on main commit 96e42b2 and the DB2026 Apache/PHP deployment guide.
This directory is isolated: no existing Java, React, HTML or CSS files are changed.
Do not publish it as the complete site. No public PHP entry point or UI adapter is provided yet.

## Implemented in this branch
- OCI8 connection to //203.249.87.57:1521/orcl, AL32UTF8, Asia/Seoul session timezone.
- Bound SQL, explicit transaction/rollback, v1.1 schema read-only preflight (six tables / 42 columns; verifies names and lane IDs only).
- Reservation policy and service: own reservation list, available lanes, create with ordered lane/member locks, member cancellation. API DTO naming follows role 02 Java code, not the JSON mock Express server.
- Policy test script (no database needed).

## School server verification (SSH)
Use the team's actual account, not the example team's account. Run in a private working directory approved by the instructor; do not clone the repository or copy source/credentials into the public web root. PHP CLI 8.1+ and OCI8 are required for this implementation. Apache's PHP runtime may differ from CLI.
```sh
php -v
php -m | grep -i oci8
export BOWLING_DB_USER="$(whoami)"
read -rs -p 'Oracle password: ' BOWLING_DB_PASSWORD; echo
export BOWLING_DB_PASSWORD
find . -name '*.php' -exec php -l {} \;
php tests/policy.php
php cli/preflight.php
unset BOWLING_DB_PASSWORD
```
Oracle password is distinct from SSH password. Never commit it, store it in an accessible web directory, or send it through HTTP.
If preflight fails, inspect the schema with the team; do not execute fresh-only DDL on the shared DB.
A preflight pass is not a full schema/constraint/integration test.

## Remaining gates (do not deploy until resolved)
1. Complete member signup/login/profile/withdrawal, session auth, CSRF, role authorization and rate limiting with v1.1 MEMBER_IDENTITY and BCrypt.
2. Implement role 03 lane/use actions, no-show scheduler/correction and bans, reallocation rules and full lock ordering; port admin dashboard data contract (currently mockDb uses incompatible statuses and fields).
3. Confirm final booking UI source: on main booking App.tsx is the Vite starter; no invented UI replacement. Convert existing Thymeleaf bindings to PHP or connect the final React build without changing layout/styles.
4. Create real public entry point, use same-origin routing under team URL, put secret configuration outside web root with authorized access, check HTTPS availability. If instructor only provides HTTP, restrict to dummy accounts and demonstration data.
5. PHP lint, policy tests, actual Oracle integration and simultaneous requests, account isolation/CSRF, UI regression and browser smoke tests. Deploy only the approved PHP/public build to team home (Apache web root), not the entire Git repository.
No production deployment or database mutation has been performed by this branch.
