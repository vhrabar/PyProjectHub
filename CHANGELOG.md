<!-- Keep a Changelog guide -> https://keepachangelog.com -->

# PyProjectHub Changelog

## [Unreleased]

## [0.1.0] - 2026-12-15

### Added

- **Open Member Alone** now sets up the workspace's shared `.venv` as the member's interpreter when the project has none yet. A notification names the interpreter and offers **Undo**. An interpreter that's already configured is never replaced. Turn this off in **Settings | Tools | PyProjectHub**.
- Projects that are already open in the IDE are marked **open** in the browser, and the open button reads **Focus** for them.
- Right-click a project in the browser to open it in a new window or in this window, copy its path, reveal its folder in the file manager, or open it in the current project's terminal. For a workspace member, the menu can open the workspace or just the member.

### Changed

- The browser opens with the projects from its last scan and refreshes them in the background. Only `pyproject.toml` files that changed since then are read again.
- The **Recently opened** sort counts every project the IDE opens, also from the Welcome screen, **File | Open** or **Recent Projects**, not only opens through PyProjectHub. Opens before this version aren't known.
- Requires PyCharm 2026.1 or later. PyCharm 2025.3 is no longer supported.

## [0.0.2] - 2026-11-01

### Changed

- On first use, the browser offers every common project folder in your home folder that exists (`PycharmProjects`, `Projects`, `projects`, `src`, `code`, `dev`, `repos`), not just `~/PycharmProjects`.
- The **Python** filter lists the versions your projects declare in `requires-python` and Python version classifiers, instead of a fixed 3.9–3.14 list.

### Fixed

- Project folders starting with `~\` now expand to home folder, in the same manner as a `~/` already did.

## [0.0.1] - 2026-10-28

### Added

- Supports PyCharm 2025.3 and later.
- **Python Projects…** on the Welcome screen and in the **Tools** menu opens a browser of the Python projects found below your chosen folders.
- **Settings | Tools | PyProjectHub** sets the folders to scan, the search depth, which folders to skip, whether hidden folders are skipped, and whether symbolic links are followed.
- Each project's `pyproject.toml` is read for its name, version, description, authors, license, `requires-python`, build backend and dependencies, including legacy `[tool.poetry]` metadata. Malformed files show what could still be read plus the problem.
- uv workspaces are grouped under their root, with members resolved from `[tool.uv.workspace]` `members` and `exclude` globs, even when they sit deeper than the search depth or the root sits outside the chosen folders.
- Search across names, descriptions, keywords, authors, dependencies and paths; filter by tool (uv, Poetry, PDM, Hatch, Flit, Maturin, setuptools) and by supported Python version; sort by name, last modified, recently opened or path. The browser remembers these choices.
- Opening a workspace member opens its workspace root by default, so the shared `uv.lock` and `.venv` are used. **Open Member Alone** opens just the package.

[Unreleased]: https://github.com/vhrabar/PyProjectHub/compare/0.1.0...HEAD
[0.1.0]: https://github.com/vhrabar/PyProjectHub/compare/0.0.2...0.1.0
[0.0.2]: https://github.com/vhrabar/PyProjectHub/compare/0.0.1...0.0.2
[0.0.1]: https://github.com/vhrabar/PyProjectHub/commits/0.0.1
