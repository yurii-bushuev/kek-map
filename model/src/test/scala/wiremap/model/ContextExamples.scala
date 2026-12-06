package wiremap.model

/**
  * Made-up contexts for the tests, each in canonical form and as `skills/wiremap/format.md` shows them: a shop's order, the stock it
  * reserves, the payment it captures and a wallet.
  */
object ContextExamples {

  val orderFile: String    = "wiremap/context/order.txt"
  val stockFile: String    = "wiremap/context/stock.txt"
  val paymentFile: String  = "wiremap/context/payment.txt"
  val walletFile: String   = "wiremap/context/wallet.txt"
  val captureFile: String  = "wiremap/job/capture-payment.txt"
  val providerFile: String = "wiremap/external/payment-provider.txt"

  val order: String =
    """# What a customer orders, from placement to delivery.
      |context order as Order {
      |  aggregate order as Order {
      |    state cancelled as Cancelled
      |    state created as Created
      |    state paid as Paid
      |    state shipped as Shipped
      |  }
      |  command cancel-order as CancelOrder {
      |    in created
      |    in paid
      |    emit order-cancelled
      |  }
      |  command pay-order as PayOrder {
      |    in created
      |    emit order-paid
      |  }
      |  command place-order as PlaceOrder {
      |    in none
      |    emit order-placed
      |  }
      |  command ship-order as ShipOrder {
      |    in paid
      |    emit order-shipped
      |  }
      |  event order-cancelled as OrderCancelled {
      |    from created
      |    from paid
      |    to cancelled
      |    trigger release-stock
      |  }
      |  event order-paid as OrderPaid {
      |    from created
      |    to paid
      |    create capture-payment
      |  }
      |  event order-placed as OrderPlaced {
      |    from none
      |    to created
      |    trigger reserve-stock
      |  }
      |  event order-shipped as OrderShipped {
      |    from paid
      |    to shipped
      |  }
      |}
      |""".stripMargin

  val stock: String =
    """# The stock of every article the shop sells.
      |context stock as Stock {
      |  aggregate stock as Stock
      |  command release-stock as ReleaseStock
      |  command reserve-stock as ReserveStock
      |}
      |""".stripMargin

  val payment: String =
    """context payment as Payment {
      |  aggregate payment as Payment
      |  command record-capture as RecordCapture
      |}
      |""".stripMargin

  // An aggregate that is a sum has no states, and its event is a fact that nothing acts on.
  val wallet: String =
    """# The customer's credit: a sum, so an aggregate with no states.
      |context wallet as Wallet {
      |  aggregate wallet as Wallet
      |  command debit as Debit {
      |    emit wallet-debited
      |  }
      |  event wallet-debited as WalletDebited
      |}
      |""".stripMargin

  val capture: String =
    """# Takes the authorised money at the provider and books it.
      |job capture-payment as CapturePayment in payment-service after 5m {
      |  call capture-on-provider
      |  trigger record-capture
      |}
      |""".stripMargin

  val provider: String =
    """external payment-provider as PaymentProvider {
      |  command capture-on-provider as CaptureOnProvider
      |}
      |""".stripMargin

  val contexts: List[(String, String)] = List((orderFile, order), (stockFile, stock), (paymentFile, payment), (walletFile, wallet))

  // Every example with its file, the contexts first.
  val files: List[(String, String)] = contexts ++ List((captureFile, capture), (providerFile, provider))

  // A model of the files given, which parse, in place of the examples' of their kind.
  def withContexts(contexts: (String, String)*): ContextModel = build(contexts.toList, Nil, Nil)

  def withJobs(jobs: (String, String)*): ContextModel = build(ContextExamples.contexts, jobs.toList, Nil)

  def withExternals(externals: (String, String)*): ContextModel = build(ContextExamples.contexts, List((captureFile, capture)), externals.toList)

  // A model of every example.
  def all: ContextModel = build(contexts, List((captureFile, capture)), List((providerFile, provider)))

  // A file of the contexts, parsed by the directory it is in, or the test fails.
  def parse(file: String, text: String): ContextFile[Declaration] = {
    val read =
      if (file.startsWith(Contexts.JobDirectory)) Contexts.parseJob(file, text)
      else if (file.startsWith(Contexts.ExternalDirectory)) Contexts.parseExternal(file, text)
      else Contexts.parseContext(file, text)
    read.fold(problems => throw new IllegalArgumentException(problems.map(_.render).mkString("\n")), identity)
  }

  def build(contexts: List[(String, String)], jobs: List[(String, String)], externals: List[(String, String)]): ContextModel =
    ContextModel(
      contexts.map((f, t) => read(Contexts.parseContext(f, t))),
      jobs.map((f, t) => read(Contexts.parseJob(f, t))),
      externals.map((f, t) => read(Contexts.parseExternal(f, t)))
    )

  private def read[D <: Declaration](parsed: Either[List[Problem], ContextFile[D]]): ContextFile[D] =
    parsed.fold(problems => throw new IllegalArgumentException(problems.map(_.render).mkString("\n")), identity)
}
