# Do Not Retry

Approaches that failed or were rejected. Each entry says what was tried, what
happened, and what to do instead.

Format:

```
## Short title (date)

1. Tried: ...
2. Result: ...
3. Instead: ...
```

## Changing repo settings from a remote session (2026-12-01)

1. Tried: setting the GitHub repo description (About) through the GitHub API from a remote editing session.
2. Result: refused with "Repository settings writes are not permitted through this proxy." The request never reached GitHub, and the session can only be granted read or push access.
3. Instead: for the description, edit `.github/about.txt` and push (see `about.yml`). For other repo settings (visibility, secrets, collaborators), change them by hand on GitHub, or from a local session on the laptop. It may work in a session that has the repo attached from the start; untested.
