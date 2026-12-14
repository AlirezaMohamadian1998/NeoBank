# The database is PostgreSQL, with the migration history squashed

The database moved from MySQL to PostgreSQL 17 because the deploy target offers managed PostgreSQL, and PostgreSQL is
the more common choice for new fintech backends. Migrations V1–V29 were squashed into one schema (V1) and one
reference-data seed (V2) instead of being translated one by one, since no production data had to be carried over.
Emails keep MySQL's matching, case-insensitive but accent-sensitive, through a non-deterministic ICU collation on the
column, so lookups and the unique constraint treat `Rene@x.com` and `rene@x.com` as the same address but `rene@x.com`
and `rené@x.com` as different ones.
