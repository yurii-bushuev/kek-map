# Contexts

The architecture says what runs and what acts on what ([extraction.md](extraction.md)). The contexts say what the system **does**: each aggregate with its states, the commands that change it and the events they write, the jobs those events create and the external systems the jobs call. [format.md](format.md#contexts) gives their files, `wiremap/context/<id>.txt`, `wiremap/job/<id>.txt` and `wiremap/external/<id>.txt`, which `wiremap` checks with or without the architecture.

These rules choose between the files `wiremap check` would accept, as the extraction rules do for the architecture. When a rule settles a choice, follow it even where you would choose otherwise. When no rule settles it, make the choice and record it as a **judgment call**: one line naming the fact it affects and why. When a rule asks for a **note**, write one line naming what and which rule. Both go in your final message, never in a file under `wiremap/`. Where `wiremap/conventions.md` differs from a rule here, the convention wins.

Nothing in the contexts is anchored: they say what the code does now, and Update re-reads the code for them (Contexts in [SKILL.md](SKILL.md)).

## When a repository has contexts

A repository has contexts when its code has an **aggregate**: one identity whose data changes through commands that the code checks against a state, such as an event-sourced entity or an entity with a state machine. The repository's domain documentation (`CONTEXT.md`, `GLOSSARY.md`, `docs/30-adr/`) names its aggregates and states; the code decides. A repository of stateless adapters, proxies or libraries has none: write no context and say so.

An aggregate written without the engines below is read by the same parts: its identity, its states, the function that decides what a command writes, the one that applies an event to the state, and the code that schedules work from what was written.

## The engines

The company's services write their aggregates with an engine in `common/ddd-tools`, under `tbank.i9t.ddd`. Two engines share its words, and the lines of the files come from the same places in both:

| In the code                                                    | In the contexts                         |
|----------------------------------------------------------------|-----------------------------------------|
| `object <Name> extends DomainContext`                          | a context and its aggregate             |
| `type State`, `type Command`, `type DomainEvent`               | the states, the commands, the events    |
| `type IntegrationEvent`                                        | what an event's application writes, which creates jobs |
| `CommandHandler.decide`                                        | a command's `emit` lines                |
| the function that applies an event (`DomainTransition`, `DomainLogic.eval`) | an event's `from` and `to` lines |
| the handler of the `Private` subscription                      | an event's `create` lines               |
| `SchedulerHandler[T].handleTask`                               | a job's `call` and `trigger` lines      |

- **The event-sourced kek-engine** has the packages `tbank.i9t.ddd.keklogic` (the pure model) and `tbank.i9t.ddd.kekengine` (persistence, replay and subscriptions). A command writes events to a journal, and the state is rebuilt by replaying them: `KekCommandHandler.decide` returns a program that writes events, `given DomainTransition` applies one, and a `TenantHandler` made with `Subscription.Private` receives what was written.
- **The engine without a journal** has the same words flat in `tbank.i9t.ddd`: `CommandHandler.decide` returns the one event of a command, `DomainLogic.eval` changes the state at once with `ZPure.set` and writes integration events with `log`, `Behavior.handle` runs both and stores the new state, a `SubscriptionWorker` receives what was written, and `DomainStore.For` names the initial state. It has no tenant tag.

### Find the aggregates

Search the production sources, never a test directory, for `extends DomainContext`: each object found is one aggregate and one context file. For each, read only what the rules below name: the context object with its `layer`; the enums or sealed traits of its `Command`, `DomainEvent`, `State` and `IntegrationEvent`; the `decide` of its command handler; the function that applies an event, with the functions it calls; the handler of its `Private` subscription; the task ADT that handler schedules; the `SchedulerHandler` of that ADT with the handlers it calls; and the services those handlers call.

### A context

- The context's id is the `tenantSlug` of its tenant tag, and its name the tag's `name`: the tag is the enum case its `layer` provides, as in `ZLayer.succeed[TenantTag](AppTenant.Installment)`, which declares itself `extends TenantTag`. The tag's `description` is the comment before the `context` line.
- Without a tenant tag, the context's id and name are its aggregate's, and its description comes from the domain documentation.
- The aggregate's id is its context object's name without `DomainContext`, in kebab-case, and its name the same words in UpperCamelCase: `ApplicationDomainContext` gives `aggregate application as Application`.
- Each case of `type State` is a state: `state <id> as <Case>`, its id the case's `name` when the enum defines one, else the kebab-case of the case's name.
- The state the aggregate starts in is `none`: the one the context passes to the engine (`ZLayer.succeed(WithdrawAggregate.Init)`, and the `Init` argument of `KekBehaviour.make` and `TenantHandler.make`; `InitState` in the engine without a journal). Write no state for it.

### Commands

- Each case of `type Command` is a command: `command <id> as <Case>`, its id by the same rule as a state's.
- Its `emit` lines are the events its arm in `decide` writes: every `writeDomainEvent(...)` the arm reaches, once each; in the engine without a journal, the one event the arm returns.
- Its `in` lines are the states in which it has an effect: the `from` states of every event it emits.

### Events

- Each case of `type DomainEvent` that a command still writes is an event: `event <id> as <Case>`. The kek-engine keeps superseded variants to replay old streams, marked `@deprecated` or by a comment naming the replacement: an event that no command writes is history, so leave it out and write a note.
- Its `from` lines are the states it is applied in with an effect. In the kek-engine, the event's case in the `given DomainTransition` holds `updateSomeOrFail { ... }`: each `case` pattern naming a state, and each alternative of a `|` pattern, is one. In the engine without a journal, `DomainLogic.eval` matches the state and then the event: a state is one when the event's arm there sets the state or logs an integration event, not when it only `fail`s or does nothing. The initial state is `none`. A path that returns or leaves the state as it is and writes no integration event (a repeated delivery the code tolerates, such as `case cancelled: WithdrawAggregate.InstallmentCancelled => cancelled`) has no effect: that state is left out.
- Its `to` lines are the states the event may leave the aggregate in, one for each: follow the function each path calls to what it returns, or read what each path passes to `ZPure.set`. A value of another case of the state is that state: a constructor of the case (`WithdrawAggregate.Cancelled(...)`), a conversion into it (`created.transformInto[WithdrawAggregate.Cancelled]`, `created.into[WithdrawAggregate.Rejected].withFieldConst(_.reason, event.reason).transform`), or a function that returns one of those. An updated value of the same case (`state.copy(...)`) leaves the state unchanged and is written nowhere.
- A path whose target depends on the event's data or on a field of the state (processing moves to aborted only once the withdraw is authorized) gives a `to` line for each state it may end in. When an event has several `to` lines, a comment inside the block says which state leads to which when they differ by the state the event is applied in, such as `# From created to cancelled; from installment to installment-cancelled; from processing it stays, or moves to aborted once the withdraw is authorized.`
- Its `create` lines are the jobs scheduled for the integration events its application writes. Follow the event's case and the functions it calls for `write(<IntegrationEvent>.<Case>(...))`, or `log(...)` in the engine without a journal; then read the arm `case <IntegrationEvent>.<Case>` of the handler of the `Private` subscription and the methods it calls: each task it schedules (`InstallmentTask.<Case>` passed to `scheduleDefault`, `schedule`, `batchSchedule` or a helper that calls them) is one `create <job>`. An arm that only returns `ZIO.unit` creates nothing.
- The engines' events trigger no command: commands come from the adapters, the HTTP endpoints, the Kafka consumers and the jobs. Write a `trigger` only for an event whose application calls a command.

### Jobs

The delayed-task engine is `common/kek-queue` (`tbank.i9t.kekqueue`): `TaskScheduler[Task]` schedules tasks, `SchedulerConsumer` polls them and `SchedulerHandler[Task].handleTask` runs them. The tasks are rows in the service's own database, so in the architecture a task is no node, and in the contexts each task type is a job.

- Each case of the task ADT (`sealed trait InstallmentTask`, `final case class ... extends InstallmentTask`) is one file: `job <id> as <Case> in <service> after <text>`. Its id is `taskName` when the ADT defines it, else the kebab-case of the class name; a variant is its own job (`create-bnpl-plus-refund-v2`).
- `in` names the service that runs the job: the workload's id by the architecture rules, which for a service of the platform is the name in its service catalog.
- What a job does is in its arm of `handleTask`: read the handler method it calls, and what that calls. Each call to an integration service or client is a `call` to a command of that external system. Each `<Behaviour>.handle(id, <Command>(...))` is a `trigger` to that command of its context; `<Behaviour>.read` is nothing.
- `after <text>` says when the job runs, from where an event schedules it: a delay with the setting that holds it and its production value (`after the settlement retry delay, 30 seconds`), the bound a scheduling helper sets (`after up to 7 days`), or how often it repeats while it finds no answer (`every 30 seconds until a status arrives`). A job scheduled with no delay has no `after`.
- The comment before the `job` line says what the job achieves, in a sentence from its handler.
- A job that no event creates any more, because no arm of the private handler schedules its task or because the integration event of that arm is written nowhere, is history: leave it out and write a note. A job with neither a `call` nor a `trigger` cannot be written: leave it out and write a note.

### External systems

- One file for each system outside the repository whose command a job calls: `external <id>`. Its id is the name of the integration that reaches it, in kebab-case: the package under `tbank.i9t.integration` that holds the service the jobs call (`pg`, `iss`, `tranches`, `tcrm`, `revizor`, `accounting`, `payment`). The architecture model gives the same system the same id, so the two read together.
- Its commands are the methods of that service or client the jobs call: `command <id> as <Method>`, the id the kebab-case of the method's name. A method no job calls is not written.
- A call made while a command is decided (a broker's details, a document number) is not a command of an external here: the contexts say what the jobs do, not where a command's input comes from.

### Descriptions

A comment before a state, a command, an event, a job or the command of an external is its description, which the viewer shows. Take it from the doc comment on the case, class or method, else from the entry of the repository's glossary (`GLOSSARY.md`, `CONTEXT.md`) that names that type, such as `Состояние — ...WithdrawAggregate.Cancelled`, in the glossary's language; else write none.

### Clashing ids

The id of a context, of a command, of an event, of a job, of an external and of the command of an external is declared once in the repository, and the engines name a task and the command it triggers alike (`InstallmentTask.CreatePayment`, `ApplicationCommand.CreatePayment`). On a clash the first in this order keeps its id: a context, a command of a context, an event, an external, a job, a command of an external. A job adds `-job` (`create-payment-job as CreatePaymentJob`); a command of an external adds `-on-<its external>` (`withdraw-on-pg as WithdrawOnPg`).

## Writing the files

Write each context's file, then the externals its jobs call, then the jobs. Run `wiremap fmt`, then `wiremap check`, fix every problem it reports and run `check` again, until it prints nothing.
