package wiremap.cli.viewer

import wiremap.model.{ContextModel, Contexts, Evidence, Model, Wiremap}

/**
  * The entry of the viewer's Scala.js build, which runs the code a page is built from, so that linking it proves that code runs in a
  * browser.
  */
object Entry {

  def main(args: Array[String]): Unit = {
    val model    = Wiremap.parseModel("service a {\n  call b\n}\nservice b\nrule no call from any service to b\n")
    val evidence = Wiremap.parseEvidence("service a {\n  at deploy.yaml | a:\n  call b at src/a.go | b.New()\n}\nservice b {\n  known | the console\n}\n")
    (model, evidence) match {
      case (Right(m), Right(e)) =>
        Wiremap.formatModel(m): Unit
        Wiremap.formatEvidence(e): Unit
        m.rules.map(Wiremap.formatRule): Unit
        Wiremap.violations(m): Unit
        Wiremap.diff(m, m): Unit
        Wiremap.report(m, e, m, e): Unit
        Data.data(m, e, Some(m), Some("shop")).render: Unit
      case _ => ()
    }

    val context  = Contexts.parseContext(
      "wiremap/context/order.txt",
      "context order as Order {\n  aggregate order {\n    state created as Created\n  }\n  command place-order as PlaceOrder {\n    in none\n    " +
        "emit order-placed\n  }\n  event order-placed as OrderPlaced {\n    from none\n    to created\n  }\n}\n"
    )
    val job      = Contexts.parseJob("wiremap/job/capture-payment.txt", "job capture-payment as CapturePayment in payment-service after 5m {\n  call capture-on-provider\n}\n")
    val external = Contexts.parseExternal("wiremap/external/payment-provider.txt", "external payment-provider {\n  command capture-on-provider as CaptureOnProvider\n}\n")
    (context, job, external) match {
      case (Right(c), Right(j), Right(x)) =>
        val contexts = ContextModel(List(c), List(j), List(x))
        Contexts.format(c): Unit
        Contexts.validate(contexts): Unit
        Contexts.toModel(contexts): Unit
        Data.data(Model(Nil, Nil, Nil, Nil), Evidence(Nil, Nil, Nil), None, None, Some(Processes.of(contexts))).render: Unit
      case _ => ()
    }
  }
}
