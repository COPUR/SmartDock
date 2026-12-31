# Upstream sync and the anonymity gate

The PR anonymity gate protects the public fork from the owner's identity and from personal data introduced by fork commits.

## Rule

1. Added diff lines are always scanned for local host paths, personal email addresses, and the owner's name or personal email.
2. Commits in the pull request range that are **not** reachable from the upstream remote are scanned the same way, including author and committer metadata.
3. Commits in the pull request range that **are** reachable from the upstream remote are upstream history. Their contributor author emails are not treated as fork leaks. Those commits are still scanned for the owner's name and the owner's personal email.
4. Upstream history is not rewritten to satisfy this gate.
5. If the upstream remote cannot be resolved, the anonymity stage fails closed.

The owner's identity is stored in the gate only as SHA-256 digests of the normalized name and personal email, so the repository does not contain those values in clear text. The GitHub organization slug is not the owner's name and is not blocked.

Upstream remote: https://github.com/ck-ys/SmartDock.git
