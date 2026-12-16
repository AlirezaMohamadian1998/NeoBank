# Admins are a config-defined identity with their own sign-in

Admins oversee the bank and read every customer's data, so they need their own sign-in, separate from customers. We
keep each Admin's credentials, an email and a BCrypt hash, only in configuration (`admin.admins[]`). The `admins`
table holds only identity (id, email, creation time), created at startup for each configured email that's missing, so
Audit Events can point to an Admin even after they are removed from configuration. Password hashes never go into the
database, and there is no Admin signup, password change or reset through the API: adding, removing or changing an
Admin is a configuration change and a redeploy.

Admins sign in at their own endpoints and become the principal `admin:<email>` with `ROLE_ADMIN`, in the session and
in the JWT `sub`. No customer email can contain `:`, so the same address can be both a customer and an Admin without
the two clashing in sessions, lockout keys or password versions. `/api/admin/**` requires `ROLE_ADMIN` and every other
authenticated endpoint requires its absence, so customers stay role-less and sessions and tokens from before Admins
existed keep working.

An Admin's password version is a fingerprint (part of the SHA-256) of their configured hash, checked like a
customer's version. A new hash in configuration ends that Admin's earlier sessions and tokens; a redeploy without one
keeps them signed in. No database column or migration is needed for it.

The alternative was storing Admins like customers, with hashes in the database and self-service password changes.
For a handful of Admins at a project this size, configuration is simpler and keeps the most powerful credentials out
of the database, at the cost of a redeploy for every change and no forgotten-password flow. Moving Admins into the
database later means a migration, a password flow and replacing the fingerprint with a stored version.
