# README template

Every project in Maid on Demand (the customer app, the partner app, the admin portal and the maid-booking server)
has a README with the same sections in the same order, so a reviewer who has read one knows where to look in the
next. Copy the block below for a new project and fill every section; write "None" rather than leave one out.

Rules for the text:

- Write for a reviewer who has 10 minutes and no context: what it is, how to run it, what to look at.
- Every claim a reviewer can check has a command, a file path or a screenshot next to it.
- Numbers (tests, endpoints, versions) come from a command run on the day; say which command.
- Screenshots live in `docs/walkthrough/<project>/` and are made by `maestro/run-walkthrough.sh`, so they can be
  made again after a UI change instead of drifting. Videos stay out of the repository: drag each into GitHub's
  editor at its place in the README, so it plays there (10 MB each on a free account).
- Long reference material (every endpoint, every error code, every setting) stays in its own document; the README
  links to it under **Reference**.

````markdown
# <Project name>

<One paragraph: what it is, who uses it, and what they can do with it.>

| | |
|---|---|
| Platforms | <Android 8+, iOS 17+, web, JVM> |
| Talks to | <the server, or nothing> |
| Code | <folders> |

## Run it in 5 minutes

<Prerequisites in one table, then the fewest commands that end with the thing running, and what to sign in with.>

## App flow

<The main journey as numbered steps, each with its screenshot. One row of screenshots per stage.>

## Video

<A link to each recording, with what it shows and how long it runs.>

## Architecture

<A Mermaid diagram of the parts and what calls what, then one paragraph per part a reviewer should know.>

## Tech stack

| Layer | Choice | Why |
|---|---|---|

## Decisions and trade-offs

<The choices a reviewer would question, each with the reason and what it costs.>

## Tests

<What is tested, where, how to run it, and today's count.>

## Known limits

<What is simulated, missing or not production-ready, in order of how much it would matter.>

## How it was built

<The order the work was done in and the practices that held it together.>

## Reference

<Links to the longer documents.>
````
