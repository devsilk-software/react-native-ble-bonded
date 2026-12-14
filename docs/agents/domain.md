# Domain docs

How the engineering skills read and write this repository's domain documentation. The repository has one context, and its files differ from the skills' defaults.

## Before exploring, read these

- **`docs/glossary.md`**: the words Bonded's API and docs use.
- **`docs/decisions.md`**: the decisions behind how Bonded is built, one table row each, numbered by section (`5`, `R1`, `A3`). Read the rows that touch the area.
- **`docs/behaviours.md`**: every behaviour Bonded promises, each tested under that exact name on both platforms.
- **`docs/architecture.md`**, before adding a feature.

## Where settled terms and decisions go

- **A term** gets an entry in `docs/glossary.md`, under Bluetooth terms or Bonded terms, in alphabetical order and plain language. This is where a skill would write `GLOSSARY.md`.
- **A decision** is a row in the matching table of `docs/decisions.md`, with the next number of its section. A changed decision is its row rewritten, never a new row that replaces it. This is where a skill would write an ADR; there is no `docs/adr/`.
- **A new behaviour** is a line in `docs/behaviours.md`; `yarn check:behaviours` then wants a test with that name on each platform.

## This repository is public

The glossary and the decisions are public. Write a decision so it stays true: no dates, versions, milestones or "for now". Plans, sequencing, strategy and comparisons with other libraries stay in the maintainer's Notion; only the migration guides name other libraries.

## Use the glossary's vocabulary

When your output names a domain concept (in a ticket title, a proposal, a hypothesis, a test name), use the term as `docs/glossary.md` defines it. Don't drift to synonyms the glossary avoids.

If the concept you need isn't in the glossary yet, either you're inventing language the project doesn't use (reconsider) or there's a real gap (note it for `/domain-modeling`).

## Flag decision conflicts

If your output contradicts a decision, say so rather than overriding it silently:

> _Contradicts R1 (reconnection never gives up by itself), but worth reopening because…_
