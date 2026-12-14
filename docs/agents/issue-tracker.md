# Issue tracker: Notion

Specs and tickets for this repository live in the maintainer's Notion, in the database **BLE specs and tickets**, which react-native-ble-dfu shares. Use the Notion tools: search for the database by name, then fetch it for its data source and properties before reading or writing.

This repository is public and the tracker is private. Never copy a ticket's ID, link or text into a commit, a pull request, a code comment or the docs; write the reason itself.

Contributors without access to that Notion open a GitHub issue instead.

## Conventions

- **Every page** has Library `react-native-ble-bonded`; every list and search filters on it.
- **Create a spec**: a page with Type `Spec`, the spec as its content.
- **Create a ticket**: a page with Type `Ticket` and its spec as Parent. A ticket that waits for another lists it in Blocked by.
- **Read a page**: fetch it; read its comments with the Notion comments tool.
- **List**: query the data source, filtered by Library and, as needed, Type and Status.
- **Comment**: add a comment to the page.
- **Triage**: set Status, as `triage-labels.md` maps it.
- **Close**: set Status `Done`, or `wontfix` with a comment saying why.
- **Pull request**: put its URL in the PR property.

## When a skill says "publish to the issue tracker"

Create a page in **BLE specs and tickets** with Library `react-native-ble-bonded`.

## When a skill says "fetch the relevant ticket"

The user gives its ID (`BLE-12`), its title or its link; fetch that page.

## Wayfinding operations

Used by `/wayfinder`. The **map** is a page whose tickets are its child pages.

- **Map**: a page with Type `Map`, holding the Notes / Decisions so far / Fog body.
- **Child ticket**: a page with Type `Ticket`, the map as Parent, and Kind `research`, `prototype`, `grilling` or `task`.
- **Blocking**: the Blocked by relation. A ticket is unblocked when every page it lists has Status `Done` or `wontfix`.
- **Frontier**: the map's children with a to-do Status, unblocked and not `In progress`; the lowest ID wins.
- **Claim**: set Status `In progress`, the session's first write.
- **Resolve**: comment the answer, set Status `Done`, then add a pointer (the gist and a link) to the map's Decisions so far.
