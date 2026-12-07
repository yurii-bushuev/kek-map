package wiremap.cli.viewer

import java.nio.file.{Files, Path, Paths}

import wiremap.model.{ContextModel, Contexts, Evidence, Model, Problem, Wiremap}

/**
  * Made-up models for the viewer's tests.
  */
object Models {

  def model(text: String): Model = Wiremap.parseModel(text) match {
    case Right(m)       => m
    case Left(problems) => throw new IllegalArgumentException(problems.map(_.render).mkString("\n"))
  }

  // The contexts of a shop, each file in canonical form, for the Processes tab: an order whose aggregate has states, which its events
  // move it to and in which its commands apply, whose commands emit events that trigger a command of the stock and create a job, which
  // calls an external system's command and triggers one of the payment.
  lazy val processes: ContextModel = {
    val order    = parsed(
      Contexts.parseContext(
        "wiremap/context/order.txt",
        """# What a buyer asks for.
          |context order as Order {
          |  aggregate order {
          |    state created as Created
          |    state paid as Paid
          |  }
          |  command pay-order as PayOrder {
          |    in created
          |    emit order-paid
          |  }
          |  # Books what the buyer asked for.
          |  command place-order as PlaceOrder {
          |    in none
          |    emit order-placed
          |  }
          |  event order-paid as OrderPaid {
          |    from created
          |    to paid
          |    trigger reserve-stock
          |    create capture-payment
          |  }
          |  event order-placed as OrderPlaced {
          |    from none
          |    to created
          |  }
          |}
          |""".stripMargin
      )
    )
    val stock    = parsed(
      Contexts.parseContext(
        "wiremap/context/stock.txt",
        """context stock as Stock {
          |  aggregate stock
          |  command reserve-stock as ReserveStock
          |}
          |""".stripMargin
      )
    )
    val payment  = parsed(
      Contexts.parseContext(
        "wiremap/context/payment.txt",
        """context payment {
          |  aggregate payment
          |  command record-capture as RecordCapture
          |}
          |""".stripMargin
      )
    )
    val capture  = parsed(
      Contexts.parseJob(
        "wiremap/job/capture-payment.txt",
        """# Takes the money at the provider.
          |job capture-payment as CapturePayment in payment-service after 5m {
          |  call capture-on-provider
          |  trigger record-capture
          |}
          |""".stripMargin
      )
    )
    val provider = parsed(
      Contexts.parseExternal(
        "wiremap/external/payment-provider.txt",
        """external payment-provider as PaymentProvider {
          |  command capture-on-provider as CaptureOnProvider
          |}
          |""".stripMargin
      )
    )
    ContextModel(List(order, stock, payment), List(capture), List(provider))
  }

  // An order whose cancelling ends in either of two states: an event with two `to` lines, each drawn to its own state.
  lazy val branching: ContextModel =
    ContextModel(
      List(
        parsed(
          Contexts.parseContext(
            "wiremap/context/order.txt",
            """context order as Order {
              |  aggregate order {
              |    state cancelled as Cancelled
              |    state created as Created
              |    state refunded as Refunded
              |  }
              |  command cancel-order as CancelOrder {
              |    in created
              |    emit order-cancelled
              |  }
              |  event order-cancelled as OrderCancelled {
              |    from created
              |    to cancelled
              |    to refunded
              |  }
              |}
              |""".stripMargin
          )
        )
      ),
      Nil,
      Nil
    )

  // What a parse returns, or the test fails.
  private def parsed[A](either: Either[List[Problem], A]): A =
    either.fold(problems => throw new IllegalArgumentException(problems.map(_.render).mkString("\n")), identity)

  // The pilot, `ticket-booking-aecor`, as the test resources of `model` describe it: one aggregate whose events move it through five
  // states, two jobs and one external system.
  lazy val pilot: ContextModel = {
    val root = "model/src/test/resources/ticket-booking/"
    ContextModel(
      List(parsed(Contexts.parseContext(s"${root}wiremap/context/booking.txt", file(s"${root}wiremap/context/booking.txt")))),
      List("confirm-booking", "expire-booking").map(id =>
        parsed(Contexts.parseJob(s"${root}wiremap/job/$id.txt", file(s"${root}wiremap/job/$id.txt")))
      ),
      List(
        parsed(
          Contexts.parseExternal(
            s"${root}wiremap/external/ticket-reservation-service.txt",
            file(s"${root}wiremap/external/ticket-reservation-service.txt")
          )
        )
      )
    )
  }

  def evidence(text: String): Evidence = Wiremap.parseEvidence(text) match {
    case Right(e)       => e
    case Left(problems) => throw new IllegalArgumentException(problems.map(_.render).mkString("\n"))
  }

  // A file of the repository, found from the working directory up.
  private def file(path: String): String = {
    def find(dir: Path): Option[Path] =
      Option(dir).flatMap(d => Some(d.resolve(path)).filter(Files.isRegularFile(_)).orElse(find(d.getParent)))
    find(Paths.get("").toAbsolutePath).map(Files.readString).getOrElse(throw new IllegalStateException(s"$path not found"))
  }

  private lazy val spec: String = file("skills/wiremap/format.md")

  // The head model of an otel-demo pull request among the report's golden tests.
  def otel(pr: Int): String = file(s"model/src/test/resources/otel/$pr/head/wiremap/model.txt")

  private def block(after: String): String = {
    val start = spec.indexOf(s"`$after`:\n\n```\n")
    val body  = spec.drop(start).dropWhile(_ != '\n').drop(2).drop(4)
    body.take(body.indexOf("```\n"))
  }

  // The example of `skills/wiremap/format.md`.
  lazy val specModel: String    = block("wiremap/model.txt")
  lazy val specEvidence: String = block("wiremap/evidence.txt")

  // Cycles (a call each way, a service that publishes to and consumes from one channel), a channel with many consumers, nested groups,
  // an outside node that starts an edge, planned nodes and edges, a node without edges, long and non-Latin ids, calls from a node to
  // itself, on a service in nested groups and on one beside its store, and techs under the names of services, stores and a channel.
  val tangled: String =
    """service accounts {
      |  call ledger
      |  read accounts-db
      |}
      |service ledger on scala {
      |  call accounts
      |  call ledger
      |  write ledger-db
      |  publish events
      |  consume events
      |}
      |service notifier {
      |  call mail.example.com
      |  consume events
      |}
      |service reporting-and-reconciliation-batch-processor {
      |  read ledger-db
      |  consume events
      |}
      |service search on go {
      |  call search
      |  consume events
      |  write search-index
      |}
      |service 注文サービス {
      |  consume events
      |  call ledger planned
      |}
      |service archiver on python planned {
      |  consume events planned
      |}
      |service gateway {
      |  call accounts
      |  call ledger
      |}
      |store accounts-db
      |store ledger-db on postgres
      |store search-index
      |store scratch on redis
      |channel events on kafka
      |external mail.example.com outside
      |external partner-webhooks outside {
      |  call gateway
      |}
      |actor user {
      |  call gateway via edge-proxy
      |}
      |actor operator {
      |  call reporting-and-reconciliation-batch-processor
      |}
      |
      |group core {
      |  member gateway
      |  group money
      |}
      |group money {
      |  member accounts
      |  member accounts-db
      |  group books
      |}
      |group books {
      |  member ledger
      |  member ledger-db
      |}
      |group search-team {
      |  member search
      |  member search-index
      |  member scratch
      |}
      |group overlapping {
      |  member search
      |  member notifier
      |}
      |""".stripMargin

  // A model of about a hundred nodes, generated the same way every time.
  lazy val large: String = {
    var seed                  = 42L
    def next(bound: Int): Int = {
      seed = seed * 6364136223846793005L + 1442695040888963407L
      ((seed >>> 33) % bound).toInt
    }
    val services              = (0 until 60).map(i => f"svc-$i%02d")
    val stores                = (0 until 18).map(i => f"db-$i%02d")
    val channels              = (0 until 10).map(i => f"topic-$i%02d")
    val externals             = (0 until 8).map(i => f"ext-$i%02d.example.com")
    val lines                 = services.zipWithIndex.map { (s, i) =>
      // Calls go to later services, so that most of the graph flows one way, plus a few calls back.
      val calls    = (0 until 2).map(_ => i + 1 + next(8)).filter(_ < services.size).map(services).distinct
      val back     = if (i % 17 == 16) List(services(i / 2)) else Nil
      val write    = if (i % 3 == 0) List(s"  write ${stores(i / 3 % stores.size)}") else Nil
      val read     = if (i % 5 == 1) List(s"  read ${stores(next(stores.size))}") else Nil
      val publish  = if (i % 4 == 0) List(s"  publish ${channels(next(channels.size))}") else Nil
      val consume  = if (i % 4 == 2) List(s"  consume ${channels(next(channels.size))}") else Nil
      val external = if (i % 9 == 4) List(s"  call ${externals(next(externals.size))}") else Nil
      val edges    = ((calls ++ back).distinct.sorted.map(c => s"  call $c") ++ external).sorted ++ read ++ write ++ publish ++ consume
      val lang     = if (i % 3 == 1) " on scala" else ""
      if (edges.isEmpty) s"service $s$lang" else (s"service $s$lang {" +: edges :+ "}").mkString("\n")
    }
    val actors                = List("actor user {", "  call svc-00", "  call svc-01", "}", "actor operator {", "  call svc-30", "}")
    val groups                = (0 until 10).map { k =>
      val members = (services.slice(k * 6, k * 6 + 4) ++ stores.slice(k * 2, k * 2 + 1)).sorted
      (s"group team-$k {" +: members.map(m => s"  member $m") :+ "}").mkString("\n")
    } :+ "group platform {\n  group team-0\n  group team-1\n}"
    // Every other store and channel has a tech.
    val tech                  = (i: Int, word: String) => if (i % 2 == 0) s" on $word" else ""
    (lines ++ stores.zipWithIndex.map((s, i) => s"store $s${tech(i, "postgres")}") ++ channels.zipWithIndex.map((c, i) =>
      s"channel $c${tech(i, "kafka")}"
    ) ++ externals.map(e => s"external $e outside") ++ actors)
      .mkString("", "\n", "\n\n") + groups.mkString("", "\n", "\n")
  }
}
