package wiremap.model
package validator

import java.nio.file.{Files, Path, Paths}

/**
  * The pilot, `ticket-booking-aecor`, as the format of the contexts describes it: its files in the test resources are sound and
  * canonical, and say what the code does.
  */
class TicketBookingSuite extends munit.FunSuite {

  // The pilot's repository root, a directory of the test resources, found from the working directory up.
  private def root: Path = {
    def find(dir: Path): Option[Path] =
      Option(dir).flatMap(d => Some(d.resolve("model/src/test/resources/ticket-booking")).filter(Files.isDirectory(_)).orElse(find(d.getParent)))
    find(Paths.get("").toAbsolutePath).fold(fail("model/src/test/resources/ticket-booking not found"))(identity)
  }

  // What the pilot's files declare, or the test fails.
  private def contexts: ContextModel =
    Repository.load(root) match {
      case Right(loaded)  => loaded.contexts
      case Left(problems) => fail(problems.map(_.render).mkString("\n"))
    }

  private def booking: Context =
    contexts.contexts.map(_.declaration) match {
      case List(one) => one
      case found     => fail(s"${found.size} contexts where the pilot has one")
    }

  private def job(id: String): Job =
    contexts.jobs.map(_.declaration).find(_.id.value == id).fold(fail(s"no job `$id`"))(identity)

  // The targets of the edges of the kind given that the item's block lists.
  private def targets(edges: List[Edge], kind: EdgeKind): List[String] =
    edges.filter(_.kind == kind).map(_.target.value)

  test("the pilot is sound, and its files are in canonical form") {
    assertEquals(Repository.validate(root), Nil)
  }

  test("the pilot is one aggregate with its five states, six commands and seven events") {
    val states = booking.aggregate.fold(fail("no aggregate"))(a => a.states.map(s => s.name))
    assertEquals(states, List("AwaitingConfirmation", "Canceled", "Confirmed", "Denied", "Settled"))
    assertEquals(booking.commands.map(_.id.value), List("cancel", "confirm", "deny", "expire", "place", "receive-payment"))
    assertEquals(
      booking.events.map(_.id.value),
      List("booking-cancelled", "booking-confirmed", "booking-denied", "booking-expired", "booking-paid", "booking-placed", "booking-settled")
    )
  }

  test("each command emits the events its decide function appends") {
    val emitted = booking.commands.map(c => c.id.value -> targets(c.edges, EdgeKind.Emit)).toMap
    assertEquals(
      emitted,
      Map(
        "cancel"          -> List("booking-cancelled"),
        "confirm"         -> List("booking-confirmed", "booking-settled"),
        "deny"            -> List("booking-denied"),
        "expire"          -> List("booking-expired"),
        "place"           -> List("booking-placed"),
        "receive-payment" -> List("booking-paid", "booking-settled")
      )
    )
  }

  test("each command applies in the states its decide function accepts, and each event moves the aggregate as its eval function does") {
    val appliedIn   = booking.commands.map(c => c.id.value -> targets(c.edges, EdgeKind.In)).toMap
    assertEquals(
      appliedIn,
      Map(
        "cancel"          -> List("awaiting-confirmation", "confirmed"),
        "confirm"         -> List("awaiting-confirmation"),
        "deny"            -> List("awaiting-confirmation"),
        "expire"          -> List("confirmed"),
        "place"           -> List("none"),
        "receive-payment" -> List("confirmed")
      )
    )
    val appliedFrom = booking.events.map(e => e.id.value -> targets(e.edges, EdgeKind.From)).toMap
    assertEquals(
      appliedFrom,
      Map(
        "booking-cancelled" -> List("awaiting-confirmation", "confirmed"),
        "booking-confirmed" -> List("awaiting-confirmation"),
        "booking-denied"    -> List("awaiting-confirmation"),
        "booking-expired"   -> List("confirmed"),
        "booking-paid"      -> List("confirmed"),
        "booking-placed"    -> List("none"),
        "booking-settled"   -> List("confirmed")
      )
    )
    // Only an event that changes the state has a `to` line: a payment that arrives leaves the booking confirmed.
    val moveTo      = booking.events.map(e => e.id.value -> targets(e.edges, EdgeKind.To)).toMap.filter(_._2.nonEmpty)
    assertEquals(
      moveTo,
      Map(
        "booking-placed"    -> List("awaiting-confirmation"),
        "booking-confirmed" -> List("confirmed"),
        "booking-settled"   -> List("settled"),
        "booking-denied"    -> List("canceled"),
        "booking-cancelled" -> List("canceled"),
        "booking-expired"   -> List("canceled")
      )
    )
  }

  test("a placed booking creates the job that reserves its seats and so confirms or denies it; a confirmed one, the job that ends it") {
    val created = booking.events.map(e => e.id.value -> targets(e.edges, EdgeKind.Create)).toMap.filter(_._2.nonEmpty)
    assertEquals(created, Map("booking-placed" -> List("confirm-booking"), "booking-confirmed" -> List("expire-booking")))
    val confirm = job("confirm-booking")
    assertEquals((confirm.name, confirm.service.value, confirm.after), ("ConfirmBooking", "booking-service", None))
    assertEquals(targets(confirm.edges, EdgeKind.Call), List("reserve"))
    assertEquals(targets(confirm.edges, EdgeKind.Trigger), List("confirm", "deny"))
    val expire  = job("expire-booking")
    assertEquals(targets(expire.edges, EdgeKind.Trigger), List("expire"))
    assertEquals(expire.after, Some("the booking's expiry time"))
    // The reservation is the command of the one system outside the repository.
    assertEquals(
      contexts.externals.map(_.declaration).map(e => (e.id.value, e.commands.map(_.id.value))),
      List(("ticket-reservation-service", List("reserve")))
    )
    // A payment that arrives starts a command from outside, which the format doesn't say: nothing triggers `receive-payment`.
    assert(booking.events.flatMap(_.edges).forall(e => e.target.value != "receive-payment"))
  }
}
