# Lessons learned in this app

What this app taught us, so it is not repeated here or in the next app. The shared list for every app is in
DevStore: https://raw.githubusercontent.com/qawalah/devstore/main/docs/lessons/LESSONS.md

Add a lesson in the same change that fixes the mistake: the rule first, then what went wrong, with the date.
Mark a lesson that would help other apps with `→ DevStore`; once it has been added to DevStore's list, change the
mark to `→ DevStore (sent <date>)`. See DevStore `docs/lessons/README.md`.

- **Source goes into a repo before the first APK goes onto a phone.** The 1.1.0 to 1.3.0 source lived only in a
  chat and was lost; 1.3.0 had to be rebuilt from release notes and has never been tried with a finger. (2026-12-22)
  → DevStore
- **Sign every build that reaches a phone with the release key, never a debug key.** Two machines' debug keys made
  1.3.0 refuse to install over 1.2.0, and the switch to the DevStore key needs one more uninstall. (2026-12-22)
  → DevStore
- **The password goes only to a host that proved, this session, that it is the saved server** (`Link.proven`,
  `PasswordGateTest`). A saved address proves nothing. (2026-12-22)
- **Only GET requests are retried.** A re-sent delete destroys its undo. (2026-12-22) → DevStore
