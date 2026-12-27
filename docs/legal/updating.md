# Updating the legal documents

This is the whole way of a change to BookkMe's privacy policy, terms of service or data processing agreement (DPA), from "this change affects the legal texts" to "the version is in effect". Other documents link here instead of repeating it. If you run your own copy, use it as a pattern: your texts, website and deadlines are your own.

**Who does what.** The director approves every text and translation, and decides when a lawyer is needed. The developer, whoever makes the change, does the rest.

## 1. Notice that the texts are affected

The developer checks this in three places, in both repositories (`bookkme` and `bookkme-client`):

- **Ticket:** the acceptance criteria of a feature ask for it.
- **Change:** the pull request that changes the behaviour also changes the drafts.
- **Release:** before a deploy or an app release, every text change since the last one is drafted, and section 5 says whether the release has to wait.

A text needs an update when a change adds or alters:

- personal data that is stored, shown to someone new or sent somewhere,
- how long something is kept, or how it is deleted,
- a provider, SDK, device permission or storage on the device,
- a security measure, a right or how to use it, a price or a promise in the terms.

The table under [Keeping the texts accurate](README.md#keeping-the-texts-accurate) lists each statement and the code that decides it.

## 2. Draft

The developer edits the drafts in `docs/legal/bookkme/`. That folder is ignored here and is a checkout of the private repository `bookkme-legal-docs`, which also holds the internal documents: the record of processing, the breach and request procedures with their logs, the transfer impact assessment and the provider agreements. Commit and push every change there, because it is their only history and backup. One change updates together:

- the document in English, Polish and Ukrainian,
- the self-hosting templates in all three languages, unless the statement is only about BookkMe,
- the annexes of the DPA and the record of processing activities,
- the statement table in [`README.md`](README.md).

For each document that changes, also write what changed, for the notice people get: one line of at most 400 characters in each language. For a new or replaced subprocessor, name it and its service.

Each document has its own versions. Change the version and the effective date in the header only of the documents that change.

## 3. Approve

The director approves the Ukrainian text first, because it prevails, then compares the English and Polish ones with it, the lines for the notice included.

Ask a lawyer when the change concerns a new purpose or legal basis, sensitive data, children, a transfer to another country, liability, prices, withdrawal rights, governing law or a new target country.

## 4. New version or correction

| State of the version | What is allowed |
|---|---|
| Only a draft | Anything |
| Online, but not announced and not published in the database | Correct it in place: `import.sh --amend` |
| Announced, published in the database or in effect | Nothing. Make a new version, also for a typing mistake |

A version people were told about must stay the text they were told about, and the database row never changes. `import.sh --amend` refuses a version whose effective date has passed. It can't see the database, so run `bookkme prod legal publish … --check` first, which says when a version is already published.

## 5. Choose the effective date

| Document | Notice before it takes effect |
|---|---|
| Terms of service | At least 15 days |
| Privacy policy | At least 15 days |
| DPA | At least 15 days. The agreement itself promises 14 for a new or replaced subprocessor |
| Prices | At least 30 days, as section 3 of the terms promises |

The 15 days come from [Regulation (EU) 2019/1150](https://eur-lex.europa.eu/eli/reg/2019/1150), Article 3(2). It covers services through which businesses offer theirs to consumers, and a change made without that notice is void. BookkMe uses one number for every document, because the DPA is part of the terms for business owners. The days start when the last person was told, so add the days the sending takes (about 1,700 people a day) and a spare day or two. Give more time when a business has to adapt something on its side. Only a legal obligation or an immediate security danger allows less, and the director decides that.

The effective date doesn't bind an existing user by itself. The privacy policy only has to be announced in time, and nobody has to accept it. A new version of the terms, or of the DPA for a business owner, applies to an existing user once they accept it in the app, and until then the version they accepted last applies.

A consumer whom a change of the service puts at a real disadvantage may end the contract free of charge for 30 days, whatever the notice was.

Then order the date and the release it belongs to:

- **The text allows something new** (more data, a new provider, a longer retention): the release goes out on or after the effective date. If it slips, nothing is wrong.
- **The text promises something new** (a shorter retention, a new right, stronger protection): the release goes out first, and the version is announced and published only when it is live. If it slips, so does the version.
- **Both:** split the release, or switch the first kind on later.

## 6. Publish

The developer, in this order:

1. Copy the approved texts to the site with `apps/site/legal/import.sh` in `bookkme-client`, and commit them. That repository is the history of every text that was online.
2. Release and deploy the site (`bookkme prod deploy site <version>`).
3. Open `https://bookkme.com/<document>/<version>` in all three languages and check the version, the date and the changed passages.
4. Publish the version in the database: `bookkme prod legal publish` ([operator guide](../operator-guide.md#publish-a-legal-document-version)). It refuses a version whose page is missing in a language.
5. Announce it, so that the last person is told at least 15 full days before the effective date. `legal publish` asks about it right after publishing; `bookkme prod legal announce` does it later ([operator guide](../operator-guide.md#announce-a-legal-document-version)). Both show how long the sending takes and warn when too little time is left. The notice names the document, the date and the link, and says what changed with the lines from [section 2](#2-draft). The DPA promises an email that names a new or replaced subprocessor and its service, so that text has to name both.
6. Release the server, the apps and the web app in the order section 5 gives.

## 7. Check on the effective date

The developer opens `https://bookkme.com/<document>` in every language and sees the new version, and signs in to the app with an existing account: it asks for the new version and for no other. The site's build fails when a text differs from the locked files, so a page that names the right version also has the right text.
