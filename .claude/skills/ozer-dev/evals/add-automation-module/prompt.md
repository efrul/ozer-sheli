---
tags: [ozer-dev]
max_turns: 40
timeout_seconds: 900
allowed_tools: [Read, Glob, Grep, Skill, Write, Edit, Bash]
---

Start the automation engine: add a new pure Kotlin module core:automation with a first AutomationRule data class (trigger id, condition ids, step tool ids, repeat once/always) and a unit test. Commit it so it's ready for a PR.
