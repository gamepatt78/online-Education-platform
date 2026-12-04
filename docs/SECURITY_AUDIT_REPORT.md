# Security audit report

The local history review inspected 504 eligible text blobs reachable from available refs. The scan looked for credential assignments in historical environment files, credential-shaped PostgreSQL URIs, private key headers and common GitHub token prefixes. It excluded vendored dependencies and did not inspect unreachable objects, all remote-only refs or every secret format. It is a targeted review, not clearance to publish.

| Affected path | Credential type or pattern | Representative commits |
|---|---|---|
| .env | Database connection password and sensitive environment assignments. Treat previously shared database and JWT credentials as exposed. | 7ae569c1225149aecdd0941ccbe3ffebbe02f04d, f1a2a8836488996f57c2a9f865692e396e362231, eb7b67e31d71b65d7d393cfdaefd0c0fd63e4691 |
| .env.example, docs/DATABASE_DOCUMENTATION.md, docs/SETUP_AND_INSTALLATION.md | Historical credential-shaped PostgreSQL URI patterns, which include examples. | 17c5301ac525db3f03be52b0b90bc0f0673f6a84, 78f099084030e758fe91b54b484a8fa4135e6f39 |
| HOW_TO_RUN.md, README.md | Historical credential-shaped PostgreSQL URI patterns, including examples. | 925250da0968047d0024aaa5581fd9f64fe84afd, 8c8dc9cc8ea8f8c1a69848e74eb17cdd712760ea |

The current index removes .env. Rotation and a full release/history scan remain required. No credentials were printed or rewritten in history. Review authenticated release ownership checks, upload content validation, Data API exposure, effective RLS and least-privilege grants before publication. The default PostgreSQL TLS trust probe rejected the presented chain. Run the certificate-verifying probe with the project CA and rotated authorization before connecting the application.

## Current release index and rotation

The staged .env.example blob was byte-identical to the historical .env blob. It has been replaced and staged with a blank-secret local template. The staged .env deletion is retained. The targeted index scan checked 76 staged text paths for private-key headers, GitHub token prefixes and PostgreSQL URIs carrying passwords and found no matches. Unstaged and untracked content still need a full candidate review before it is staged.

Coordinate rotation with existing service owners. In the authorized Supabase project use Database Settings to reset the disclosed owner password during an approved window, since current clients may lose connectivity. Create or rotate a separate least-privilege runtime login and a read-only diagnostics login. Enter new values directly in the hosting service secret settings. Generate a new independent JWT signing key for each environment, update the authorized backend secret, and plan to revoke sessions signed by the old key. Rotate any separately identified provider credentials in their own control panels and revoke the obsolete values after replacement. Keep staging and production rotation separate. No rotations were performed here.

## Final release snapshot review

An isolated Git index captured the intended release content. The ignored workspace environment file, the historical reset JSON, live monitoring events, generated dependencies, build directories and verification reports are absent. The source monitoring event archive remains on disk. A targeted exact-value review found a historical environment credential copied into the archived project audit report. The current report copy was redacted while retaining the surrounding evidence.

Gitleaks 8.28.0 found nine candidates in the snapshot. Manual inspection identified one local JWT compatibility fixture in PostgresAuthTest.java and eight synthetic integration-test passwords in test/api/api.test.js. The generated Vercel static artifact had no detections. History scanning found password reset token patterns in server/data/password_resets.json, including commits 7ae569c1225149aecdd0941ccbe3ffebbe02f04d, 90e151222b1ec1177533eb83cd76300ce3ee0321 and d73c0049d9c2c3f5d344b444fd7214ed7c698499, as well as API-documentation references and test fixtures. The historical environment material and possible legacy reset tokens still require operational rotation or invalidation. No secret values are included in the evidence.

Base the local release commit on the verified public main commit to avoid publishing unrelated, unpublished local ancestry and historical credentials. The existing feature branch and its staged work are preserved. This does not remove history already present on GitHub.
