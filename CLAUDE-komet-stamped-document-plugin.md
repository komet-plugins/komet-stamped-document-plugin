# komet-stamped-document-plugin — Project Notes

<!-- This file is for hand-authored, project-specific information.
     It is created by ws:scaffold-init but never overwritten.
     Commit this file to git. -->

## Architecture

### Who a commit names (IKE-Network/ike-issues#1399)

Komet commits a document through the person's own `git`. A commit of the
person's own work names whom git's environment names: the IKE Dashboard
starts Komet with git's author and committer variables set to the person.
A commit of the assistant's own work has the assistant as git author and
the person as committer. Komet reads the two from the dashboard's file of
authors, `~/.ike/authors.properties` (KEC, 2026-11-21: Komet reads the file
itself). With no file, or no assistant in it, every commit is written as
before.

A person can open Komet with no assistant (KEC, 2026-11-22). The dashboard
then sets `IKE_ASSISTANT=none` in Komet's environment, beside git's
variables. Komet still reads the file and passes the assistant over
(`CommitAuthors.current`), so the assistant's own work is committed as the
person. The tools Komet starts inherit the variable.

The assistant's own work is a pending edit that the Komet assistant alone
wrote (`DocumentEditor.assistantsOwn`), a document the assistant made, and a
narration. An edit the person wrote into, alone or with the assistant on a
paired document, is the person's (KEC, 2026-11-21). An annotation the
assistant proposes is the person's signed statement, so it stays the
person's commit.

### Who is responsible for an author's work (IKE-Network/ike-issues#1399)

An assistant is an author concept of its own, and so is an address the
person committed under before each had an identity address (the file's
optional `person.earlier` line). One semantic of the starter set's
Responsible person pattern on such a concept names the person, and the
reason: Directed assistant or Earlier identity. Komet writes it, if it is
absent, when it reads a document whose history has a commit by that author
(KEC, 2026-11-23). It adds a record and never changes one, and writes it
even when Komet was opened with no assistant, since the record is about
commits already made. The record and the author's concept are in the
Development module, so both are knowledge and are synchronized.

Review then shows "KEC Claude, directed by Keith E Campbell" and "Keith E
Campbell (earlier commits)". With no record an author is shown by name.

An author concept made from now on has its address in the fully qualified
name, "Keith E Campbell (kec@komet.ike.network)", and the name alone as its
regular name. A concept that is there already keeps the name it has.

### Who committed a commit (IKE-Network/ike-issues#1399, decision 7)

A STAMP has a commit's author and not its committer. Review reads the
committer from the repository, where it reads a commit's subject
(`CommitSummaries`). Nothing is written to the store, and with no working
tree no committer is shown.

The committer is shown where it is not the author: "Committed by Keith E
Campbell". A commit of an assistant's work that the responsible person did
not commit is marked: "Committed by Ada Lovelace (ada@example.test), not by
Keith E Campbell". An assistant is an author whose record has the reason
Directed assistant, so with no record nothing is marked. A committer that is
an earlier identity of the person counts as the person, and its address is
shown. A person's own commit is never marked.

A commit is found by the SHA that the store has for its STAMP. A commit that
only annotates has none there, and a rebased one has another SHA, so these
are found by author and author time: the second of the STAMP's time
(`Committers.commits`).

Retract… names the commit that recorded an annotation, and the card asks
whether it has read a commit that only annotates or retracts. Both ask
`CommitSummaries` (`annotationCommits`, `retractionCommits`), never the SHAs
the store has. Where an author has several commits in one second, the file's
own history says which of them annotated it.

### The time of a commit's STAMP

Git dates a commit in whole seconds, and a STAMP's time has milliseconds. A
STAMP is its five values, and the store keeps one version of a component
under a STAMP, so two commits of a file by one author in one second would be
one STAMP, and the later commit's lines would take the place of the earlier
commit's. So within a second the order of the file's history decides
(KEC, 2026-12-30, "Order by history"): the first commit of a second has
git's time, and each further commit of that second is a millisecond after
the one before it. `CommitTimes` is the one place that says so. The two
materializers, `GitStampBridge` and `Committers` all ask it, so the store,
the card's reading of git and the search for a commit by author and time
agree. A commit that git dates in an earlier second than the commit before
it keeps git's time.

A document that an earlier build stored with two such commits at one time is
rebuilt from git when it is next materialized, and the run's note says so.
Where it cannot be dropped (an edit pending, shared, cited from outside),
those commits are written again, each at its own time.

To read a document as a commit left it, ask the store for the commit's time
(`GitDocumentMaterializer.commitTime`), not git.

## Key Classes

- `CommitTimes`: the time of each commit's STAMP in a file's history
  (`of`), and git's second for a STAMP's time (`gitTime`).
- `CommitAuthors`: the file of authors, and the variables for a commit of
  the assistant's work (`assistantsWork`).
- `ResponsiblePersons`: writes the record (`recordIfAbsent`), reads it
  (`of`), and names an author for review (`authorName`). A place in the
  card that names a STAMP's author uses `authorName`, not `StampNames`.
- `Committers`: reads the committers of a working tree's commits (`read`,
  one `git log` for each HEAD) and compares each with the record. A place in
  the card that shows a STAMP's commit asks `CommitSummaries.committed`, or
  `committerDiffers` for the mark alone.
- `DocumentCommit`: `write`, `first` and `annotate` take those variables;
  with none, a commit is git's own, as before.

## Testing Notes

- `AssistantCommitTest` and `CommitAuthorsTest` use invented names. Their
  scratch repositories set `core.hooksPath=/dev/null`, so a runner's global
  hook cannot change what they assert.
- `GitStampTermsTest` checks that KEC Claude's author concept is not Keith's
  (decision 3).
- `ResponsiblePersonsIT` gives each test people of its own, with invented
  names, since a store has one concept for each author. It sets `user.home`
  for the file of authors the materializer reads.
- `CommittersIT` writes its records with `ResponsiblePersons.recordIfAbsent`,
  and gives each commit an hour of its own, since a commit that only
  annotates is found by its author and second, and two commits of one author
  in the same second would be found together.
- `AnnotationCardIT` drives a real card in a shown window under Monocle. It
  waits for the second to pass after a comment, as a person's hands do: two
  comments of one author in one second are both found by author and second,
  and Retract… then names each commit with the first comment's text. A
  retraction in the comment's own second no longer needs the wait:
  `CommitTimes` puts it a millisecond after the comment (tried without the
  wait on 2026-12-30, and `SameSecondCommitIT`). It lets the card's reading
  end before it closes the card.
- `SameSecondCommitIT` gives each test a day of its own and dates its commits
  with both of git's date variables, since its tests are about commits that
  git dates in one second.
- A key test needs the text area on the screen: with no skin it has no key
  handlers of its own (`MarginNoteIT`).
