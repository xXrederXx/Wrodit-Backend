# Wrodit Security Review

## A. Executive Summary

The backend has generally consistent ownership checks for post/comment updates and deletes, BCrypt password hashing, database-level vote uniqueness, and JWT signature validation for API requests. However, the full-database backup is available to every authenticated user and exposes password hashes. Comment creation also fails to validate parent/post relationships. Authentication abuse protection is incomplete because the bearer-only rate limiter does not cover signup or login.

## B. Vulnerability Overview

| # | Severity | File | Lines | Vulnerability | Confidence |
|---|----------|------|-------|---------------|------------|
| 1 | 🔴 CRITICAL | src/main/java/ch/bbcag/wrodit/controllers/BackupController.java; src/main/java/ch/bbcag/wrodit/services/BackupService.java; src/main/java/ch/bbcag/wrodit/dto/response/backup/UserBackupDTO.java | 36-37; 45-67; 7-11 | Authenticated users can export the entire database, including BCrypt password hashes | 10/10 |
| 2 | 🟠 HIGH | src/main/java/ch/bbcag/wrodit/services/CommentService.java; src/main/java/ch/bbcag/wrodit/mapper/CommentMapper.java | 52-57; 86-92; 17-21 | Child comments are not validated against the parent comment or post | 9/10 |
| 3 | 🟠 HIGH | src/main/java/ch/bbcag/wrodit/security/ratelimit/RateLimitFilter.java; src/main/java/ch/bbcag/wrodit/controllers/AuthController.java | 28-35; 76-96 | Login and signup are not protected by the bearer-only rate limiter | 9/10 |
| 4 | 🟡 MEDIUM | src/main/resources/application.properties | 23-28 | Production SQL and bound parameters are logged | 9/10 |
| 5 | 🟡 MEDIUM | src/main/java/ch/bbcag/wrodit/controllers/PostController.java; src/main/java/ch/bbcag/wrodit/controllers/CommentController.java; src/main/java/ch/bbcag/wrodit/controllers/ThreadController.java | 100-101; 70-71; 91-92 | Pageable endpoints accept unbounded page sizes | 9/10 |
| 6 | 🟡 MEDIUM | src/main/java/ch/bbcag/wrodit/security/SecurityConfig.java | 77-80 | CORS allows every origin | 8/10 |
| 7 | 🟡 MEDIUM | src/main/java/ch/bbcag/wrodit/GlobalExceptionHandler.java; src/main/java/ch/bbcag/wrodit/dto/request/AuthRequestDTO.java | 66-79; 11-15 | Duplicate signup responses reveal account existence and email format is not validated | 8/10 |
| 8 | ⚪ LOW | src/main/java/ch/bbcag/wrodit/repos/CommentRepository.java; src/main/java/ch/bbcag/wrodit/util/JwtUtil.java | 14-30; 10-16 | Recursive counting uses `UNION ALL`; rate limiting parses JWT claims without signature verification | 7/10 |

## C. Critical Findings

### Finding 1: Unrestricted database backup

- **Severity:** Critical
- **Confidence:** 10/10
- **Affected endpoint:** `GET /backup`
- **Affected files:**
  - `src/main/java/ch/bbcag/wrodit/controllers/BackupController.java`
  - `src/main/java/ch/bbcag/wrodit/services/BackupService.java`
  - `src/main/java/ch/bbcag/wrodit/dto/response/backup/UserBackupDTO.java`
- **Description:** `/backup` loads every user, thread, subscription, post, comment, and vote and exposes the complete result to any valid authenticated principal. `UserBackupDTO` includes each user's BCrypt password hash.
- **Root cause:** The controller has no administrative role or dedicated authorization check. Security configuration authenticates all requests outside explicitly public routes, but does not require an admin role for backup access.
- **Impact:** An ordinary account can disclose all account data and password hashes. BCrypt hashes can be subjected to offline cracking, while the rest of the export reveals platform-wide relationships and private values.
- **Remediation:** Restrict `/backup` to an explicit administrative role, preferably a separate `ADMIN` authority; remove password hashes from any HTTP response; use a server-side, audited, scoped backup mechanism; add cache controls and audit logging.

## D. Additional High-Risk Findings

### Finding 2: Comment-parent and post relationship not validated

- **Severity:** High
- **Confidence:** 9/10
- **Affected endpoint:** `POST /comments/`
- **Affected files:**
  - `src/main/java/ch/bbcag/wrodit/services/CommentService.java`
  - `src/main/java/ch/bbcag/wrodit/mapper/CommentMapper.java`
- **Description:** Creation requires exactly one of `postId` or `parentId`, but no check confirms that a supplied parent exists or belongs to a consistent post. A child comment can therefore point to a parent from another post or to an arbitrary parent ID.
- **Impact:** The comment graph becomes inconsistent and comment listings/counting may expose or misclassify unrelated discussions.
- **Remediation:** Resolve and validate parent/post entities before saving. Require that nested comments use the parent post, forbid nesting across posts, verify parent existence, reject circular relationships, and enforce a maximum nesting depth.

### Finding 3: Authentication endpoints lack rate limiting

- **Severity:** High
- **Confidence:** 9/10
- **Affected endpoints:** `POST /auth/signup`, `POST /auth/signin`
- **Affected files:**
  - `src/main/java/ch/bbcag/wrodit/security/ratelimit/RateLimitFilter.java`
  - `src/main/java/ch/bbcag/wrodit/controllers/AuthController.java`
- **Description:** The rate-limit filter applies buckets only when a bearer authorization header is present. Signup and signin requests normally have no bearer token, so they bypass both read and write buckets.
- **Impact:** Attackers can attempt credential stuffing and brute-force login attempts or automate account creation without application-level throttling.
- **Remediation:** Add independent unauthenticated-IP and account-specific limits for signin/signup. Add generic 401 responses, temporary lockout or progressive delay, and rate-limit before password hashing and user lookup.

## E. Endpoint and Entity Assessment

| Endpoint | Authentication | Authorization/Ownership | Validation | Data exposure risk |
|---|---|---|---|---|
| `GET /backup` | Required | No admin role | N/A | Critical: full database and hashes |
| `POST /auth/signup` | Public | N/A | Password, username, and email size rules | Medium: duplicate account disclosure |
| `POST /auth/signin` | Public | Password verification | Password and username validation | Medium: brute-force risk |
| `POST/PATCH/DELETE /posts/**` | Required | Create owner and update/delete owner checks are present | Create and update validation mostly present | Low-Medium |
| `POST/PATCH/DELETE /comments/**` | Required | Update/delete owner checks are present | Parent/post relationship validation is incomplete | High |
| `GET/PUT/DELETE /posts/{id}/vote` | Required | Vote operations use authenticated user ID | Vote range -1 to 1 | Low |
| `GET/PUT/DELETE /comments/{id}/vote` | Required | Vote operations use authenticated user ID | Vote range -1 to 1 | Low |
| `GET /users/{id}` | Required | Public response omits email | N/A | Medium if public profile enumeration is unintended |
| `GET /users/self` | Required | Uses JWT `userId` claim | N/A | Low |
| `DELETE /users/` | Required | Uses JWT `userId` claim | N/A | Low |
| `GET /threads/{id}` and `/stats` | Required | No private-thread model found | N/A | Medium if subscription/thread privacy is intended |
| `GET /threads/` | Required | `userId` query parameter is not restricted to the caller | Page size unbounded | Medium |
| `GET /posts/{id}/countcomments` | Required | No object-level restriction | Recursive database query | Medium |

Ownership checks for post/comment updates and deletes are based on the authenticated JWT `userId` claim rather than client-controlled IDs. Post and comment vote entities are associated with the authenticated user and have unique database constraints for `(user, post/comment)`.

## F. Remaining Security Hardening

1. **SQL and bind logging:** `spring.jpa.show-sql=true`, Hibernate SQL DEBUG, and BasicBinder TRACE may expose account values or content in production logs.
2. **Unbounded pagination:** Spring `Pageable` parameters have no `@PageableDefault`, maximum-size, or application-level cap.
3. **CORS:** `allowedOrigins("*")` permits browser-originated requests from arbitrary origins.
4. **Account enumeration:** Duplicate username/email database violations return the duplicate value in a 409 response.
5. **Email validation:** Signup accepts arbitrary strings for email because it does not use `@Email`.
6. **Rate-limit claim trust:** `JwtUtil.extractUserId` parses signed JWT claims without signature verification. The resource server validates the real token afterward, but the filter can assign bucket state based on attacker-chosen claims.
7. **Recursive count:** The native recursive comment query uses `UNION ALL` and is not cached or bounded by depth. Malformed/cyclic graph data could increase database cost.

## G. Authentication and JWT Assessment

- Passwords are hashed with BCrypt on registration.
- Password policy requires 8-255 characters, upper/lowercase, digits, and symbols.
- JWT generation uses HS256 and a configured secret of at least 32 characters.
- JWTs expire after 14 days.
- Spring's OAuth2 resource server validates JWT signatures and expiration.
- The implementation does not explicitly configure issuer or audience validation.
- Token lifetime is comparatively long; HTTP-only cookie/refresh-token handling is not present because the API is bearer-header based.
- Login and signup lack per-IP/per-account application rate limits.

## H. Remediation Roadmap

### P0

1. Restrict `/backup` to an administrator role.
2. Remove password hashes and all unnecessary account secrets from HTTP exports.
3. Rotate the JWT secret if it has ever been exposed or committed.

### P1

1. Validate comment parent/post relationships and prevent cycles.
2. Add unauthenticated authentication-endpoint rate limits.
3. Return generic login and signup conflict responses.
4. Validate email format and enforce duplicate account checks explicitly.

### P2

1. Add maximum page sizes and safe sorting defaults.
2. Disable SQL parameter logging outside test environments.
3. Restrict CORS to trusted origins.
4. Add issuer/audience/issued-at checks and shorten JWT lifetime.

### P3

1. Replace recursive comment counting with a bounded iterative or materialized count.
2. Add audit logging for backup exports and privileged operations.
3. Add security headers and cache policies for sensitive endpoints.
