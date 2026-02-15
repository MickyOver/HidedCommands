# Contributing

Thanks for contributing to HideCommands.

## Quick Start

1. Fork the repository and create a feature branch.
2. Keep changes focused and atomic.
3. Update docs when behavior changes.
4. Open a Pull Request with a clear description.

## Development Notes

- Project uses Maven multi-module structure: `core`, `velocity`, `paper`.
- Keep protocol changes in `core` compatible with both sides when possible.
- Avoid committing generated/build files.

## Pull Request Checklist

- Code compiles locally.
- Relevant behavior tested on Velocity + Paper setup.
- README/docs updated if needed.
- No unrelated refactors mixed into the same PR.
