# Email-first signup

Signup takes only an email. `POST /api/customers` mails a single-use link, and the customer chooses a name and password
at `POST /api/customers/signup-completion`, which creates the customer with the email stored behind the link. Until
then there is no customer row, so there is no "unverified customer" state, no verified flag, and no change to login.

We first planned the usual flow: create the customer with a password, mark it unverified, and let a new signup for an
unverified email take it over, so nobody could squat on someone else's address. That opens a takeover: a victim signs
up, an attacker signs up again with the victim's email and their own password, and the victim then clicks the link
they expected and verifies the account with the attacker's password. Taking the password only at the link closes it:
whoever reads the inbox finishes signup, any number of pending links are harmless, and squatting is impossible because
nothing exists before the link is used.

Signup answers `202` with no body for every email, and an address that is already a customer gets a "someone tried to
sign up with your email" notice instead of a link, so the endpoint can't be used to find out who is a customer. Links
are random 32-byte tokens kept in Redis as SHA-256 hashes with a 24-hour expiry, so expiry needs no cleanup job and
reading Redis doesn't hand out working links. The cost is a public API that differs from a typical one-step register
call, and two requests and an email round trip before a customer exists.
