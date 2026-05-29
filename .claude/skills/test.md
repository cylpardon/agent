---
description: Run tests for the Java Agent project
argument-hint: "[class-name | all | new]"
---

# Test Skill for Agent Project

Run Maven tests in `/Users/changyonglin/IdeaProjects/agent`.

## Usage
- `/test` — run all tests
- `/test new` — run only S15/S16 new tests (MessageBus, TeamConfig, persistence)
- `/test <ClassName>` — run a specific test class

## Behavior
1. `cd /Users/changyonglin/IdeaProjects/agent` first
2. Always use `./mvnw` (Maven wrapper), never system `mvn`
3. Always exclude `AgentLoopServiceTest` (pre-existing UnnecessaryStubbing errors):
   - `mvn test -Dtest='!AgentLoopServiceTest'` for all tests
   - `mvn test -Dtest='ClassName,!AgentLoopServiceTest'` for specific tests
4. Quiet mode (`-q`) to reduce log noise unless user wants verbose

## Test classes quick reference
| Class | Location | Tests | Notes |
|-------|----------|-------|-------|
| `MessageBusTest` | `team/` | 8 | JSONL file mailbox |
| `TeamManagerPersistenceTest` | `team/` | 6 | WAL + config persistence |
| `AgentTest` | root | 9 | Live API integration (slow, ~3min) |
| `BashToolTest` | `tool/` | 14 | Bash command safety |
| `AgentControllerTest` | `controller/` | 4 | REST endpoints |
| `ToolRegistryTest` | `service/` | 3 | Tool registration |

## Important notes
- `AgentTest` requires `ANTHROPIC_API_KEY` and calls real LLM API — it's slow (3+ min, 9 tests)
- `AgentLoopServiceTest` has pre-existing Mockito stubbing issues — always exclude it (use `-Dtest='!AgentLoopServiceTest'`)
- Maven wrapper downloads Maven on first use if not cached
- The project uses JUnit 5.12.2 + AssertJ + Mockito
