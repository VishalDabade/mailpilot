# Database connections

Each service (identity, platform, audience, content, campaign, delivery) has its own HikariCP pool to the
one shared PostgreSQL database. This page says how the pools are set up, what made them run out, and how to
find out what holds connections when it happens again.

## Sizes

| Setting | Default | Meaning |
|---|---|---|
| `DB_POOL_SIZE` | 10 | Most connections one service may hold |
| `DB_POOL_MIN_IDLE` | 2 | Idle connections kept open; extra ones close after 5 minutes |

One installation holds at most 6 × `DB_POOL_SIZE` (60) connections, and usually far fewer, since idle ones
shrink to 2 per service. PostgreSQL allows `max_connections` (300 on the office server). **Every copy of
MailPilot pointed at the same database counts**: the server, and any developer computer using the server's
database. Keep that sum below `max_connections`, with room for psql, backups and Flyway.

## What happened (December 2026)

The logs showed `HikariPool-1 - Connection is not available, request timed out after 40000ms (total=9,
active=0, idle=9, waiting=0)`, mostly in the outbox worker of every service at the same moment, and once
`request timed out after 14959911ms (total=0 …)`.

- **No connection was in use** (`active=0`): it was not a leak. The pool held idle connections that were
  **dead**: the network to the database had changed (a laptop sleeping for four hours, a VPN or Wi-Fi
  change), and PostgreSQL or a firewall had dropped them. Borrowing one meant validating it, waiting for the
  dead socket, throwing it away and trying the next, then failing to open a new one while the network was
  down. That took longer than the 30-second wait, so the caller got the error.
- **Nothing ended a hung query.** The PostgreSQL driver's default `socketTimeout` is 0: a query whose
  network broke halfway waits for an answer forever, and its thread keeps its connection. Enough of those and
  the pool is truly full until the service restarts.
- **Connections were held while calling other systems.** Every outbox event handler ran inside a database
  transaction, including the HTTP push of events to other services (up to 12 seconds per event when a
  service is slow or down). Contact and suppression list uploads kept a transaction open while storing the
  file (up to 50 MB) in MinIO and reading it back. The image and export clean-up jobs deleted files from
  MinIO one by one inside one transaction.
- Not causes (checked): `spring.jpa.open-in-view` is off in every service; campaign sending, mailbox
  reading (IMAP and Microsoft Graph), pre-send link checks, provider tests and answers to replies all call
  out between short transactions, never inside one; the outbox and the workers claim work with
  `FOR UPDATE SKIP LOCKED` in short transactions; no transaction was found idle in the live database.

## The fix

In each service's `application.yml` (`spring.datasource.hikari`):

| Setting | Value | Why |
|---|---|---|
| `keepalive-time` | 1 min | Idle connections are pinged, so dead ones are replaced before code borrows them |
| `max-lifetime` | 30 min | Connections are renewed before firewalls or the server drop them |
| `minimum-idle` / `idle-timeout` | 2 / 5 min | Fewer idle connections sitting on the database |
| `validation-timeout` | 3 s | A dead connection is recognised quickly |
| `leak-detection-threshold` | 60 s (`DB_LEAK_DETECTION_MS`) | A connection held longer is logged with the stack trace of the code holding it |
| `connectTimeout` | 10 s | Opening a connection gives up instead of hanging |
| `socketTimeout` | 300 s (`DB_SOCKET_TIMEOUT_S`) | A query waiting longer for the database ends with an error and frees its connection |
| `tcpKeepAlive` | true | The operating system notices broken connections too |
| `idle_in_transaction_session_timeout` | 10 min (`DB_IDLE_IN_TX_TIMEOUT`) | PostgreSQL ends a session left open inside a transaction (a real leak) |
| `ApplicationName` | the service's name | `pg_stat_activity` shows which service holds each connection |

In the code, with the business logic unchanged:

- **Outbox** (`OutboxDispatcher`): a handler that writes nothing (`EventHandler.transactional()` false,
  which the HTTP event forwarder is) runs without a transaction. Its "done" mark is written once it
  succeeds, so it still runs at most once per event.
- **Contact import and suppression list uploads**: the file is stored and read with no transaction open;
  only the save is a (short) transaction.
- **Image and export clean-up**: database work in short transactions, file deletion outside them.

## When it happens again

1. Which service holds the connections, and what they do:

   ```sql
   select application_name, client_addr, state, count(*),
          max(now() - xact_start) as longest_transaction,
          max(now() - state_change) as longest_in_state
   from pg_stat_activity where datname = current_database()
   group by 1, 2, 3 order by 4 desc;
   ```

   - many `active` with a long `longest_transaction`: slow queries (look at `query` for those rows);
   - `idle in transaction`: a leak; it is ended after 10 minutes, and the service's log has an
     `Apparent connection leak detected` stack trace pointing at the code;
   - many `idle` from an unexpected `client_addr`: another copy of MailPilot (a developer computer)
     pointed at the same database.
2. In the service's log: `Apparent connection leak detected` (with the code that held the connection) and
   `Connection is not available` (look at `active=` and `idle=`: active at the maximum means the pool is
   really used up; idle connections and active=0 means the network to the database).
3. Stop copies of MailPilot that should not use this database before raising `DB_POOL_SIZE`.
