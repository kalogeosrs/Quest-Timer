# Quest Timer

A RuneLite plugin that automatically times quest completions and stores one personal completion time per quest.

## Current development build

- Detects the standard RuneLite quest-start chat message, including speedrun starts.
- Displays a small in-game timer overlay while a quest is being timed.
- Stops the timer when RuneLite reports the active quest as finished or a quest-completion message is received.
- Stores personal completion times in the active RuneLite profile.
- Shows all quests in alphabetically sorted Completed and Incomplete sections.
- Both sections can be collapsed independently.
- Search filters both sections as you type.
- Restores an active timer after RuneLite restarts; elapsed time currently continues through logout/restarts.

The community-average line is currently a placeholder. A public community service has not yet been connected. That feature will require a reviewed network implementation, a clear disclosure of the data submitted, and a server that aggregates anonymous quest durations.

## Development

Use IntelliJ IDEA Community Edition and Java 11. Open this directory as a Gradle project and run the `run` Gradle task. The development client will launch with Quest Timer loaded.

The RuneLite Plugin Hub requires Java 11-compatible source, a public GitHub repository, a BSD-2-Clause license, and a submission pull request to the Plugin Hub repository.
