package wiremap.model
package parser

class ParserSuite extends munit.FunSuite {

  private def model(text: String): String =
    Wiremap.parseModel(text).fold(problems => fail(problems.map(_.render).mkString("\n")), Wiremap.formatModel)

  private def evidence(text: String): String =
    Wiremap.parseEvidence(text).fold(problems => fail(problems.map(_.render).mkString("\n")), Wiremap.formatEvidence)

  test("loose whitespace, CRLF and a missing final newline are accepted") {
    val loose         = "service   checkout{  \r\n    call   b   via   g  \r\n      }\r\nservice b\r\n\r\n\r\nrule   no   call ,read   to b"
    assertEquals(model(loose), "service b\nservice checkout {\n  call b via g\n}\n\nrule no call, read to b\n")
    val looseEvidence = "service checkout {\n at   a.go   |   x  |  y   \n      call b   known   |   in the console\n}"
    assertEquals(evidence(looseEvidence), "service checkout {\n  at a.go | x  |  y\n  call b known | in the console\n}\n")
  }

  test("a name comes after `as`, right after the id, and takes any token, whose shape the validator checks") {
    assertEquals(
      model("service   ab-c   as   AbC   planned{\n}\nexternal x as x.Y outside\nservice as as As\n"),
      "service ab-c as AbC planned\nservice as as As\nexternal x as x.Y outside\n"
    )
  }

  test("a name is one token, before outside and planned") {
    assertEquals(errors(Wiremap.parseModel("service a as\n")), List("wiremap/model.txt:1: column 13: expected a space, found the end of the line"))
    assertEquals(errors(Wiremap.parseModel("service a as {\n}\n")), List("wiremap/model.txt:1: column 14: expected a name, found `{`"))
    assertEquals(
      errors(Wiremap.parseModel("service ab as A B\n")),
      List("wiremap/model.txt:1: column 16: expected `{` or the end of the line, found ` B`")
    )
    assertEquals(
      errors(Wiremap.parseModel("service a planned as A\n")),
      List("wiremap/model.txt:1: column 18: expected `{` or the end of the line, found ` as A`")
    )
  }

  test("a tech comes after `on`, after the name and before outside and planned, and takes any token, whose shape the validator checks") {
    assertEquals(
      model("store   db   on   postgres{\n}\nservice cart as Cart on csharp planned\nchannel on on Kafka-3 outside\n"),
      "service cart as Cart on csharp planned\nstore db on postgres\nchannel on on Kafka-3 outside\n"
    )
  }

  test("a tech is one token, after the name and before outside and planned") {
    assertEquals(errors(Wiremap.parseModel("store a on\n")), List("wiremap/model.txt:1: column 11: expected a space, found the end of the line"))
    assertEquals(
      errors(Wiremap.parseModel("store a on postgres:16\n")),
      List("wiremap/model.txt:1: column 20: expected `{` or a space or the end of the line, found `:16`")
    )
    assertEquals(
      errors(Wiremap.parseModel("service a on go as A\n")),
      List("wiremap/model.txt:1: column 16: expected `{` or the end of the line, found ` as A`")
    )
    assertEquals(
      errors(Wiremap.parseModel("store a outside on redis\n")),
      List("wiremap/model.txt:1: column 16: expected `{` or the end of the line, found ` on redis`")
    )
  }

  test("a selector takes a tech after its kind, and an evidence block a tech anchor between its own and its edges'") {
    assertEquals(
      model("rule no edge from any service on go, any store to any store on redis except from any channel on kafka\n"),
      "rule no edge from any service on go, any store to any store on redis except from any channel on kafka\n"
    )
    assertEquals(
      evidence("store db {\n  write x at a | b\n  on   postgres   at   compose.yaml   |   image: postgres:16\n  at c | d\n}\n"),
      "store db {\n  at c | d\n  on postgres at compose.yaml | image: postgres:16\n  write x at a | b\n}\n"
    )
    assertEquals(
      errors(Wiremap.parseEvidence("store db {\n  on postgres\n}\n")),
      List("wiremap/evidence.txt:2: column 14: expected a space, found the end of the line")
    )
  }

  test("a via id may be any or group, which no node id may be") {
    val text = "service a {\n  call b via any\n  write c via group\n}\nservice b\nstore c\n"
    assertEquals(model(text), text)
  }

  private def errors(parsed: Either[List[Problem], ?]): List[String] = parsed.left.map(_.map(_.render)).left.getOrElse(Nil)

  test("malformed model lines give located errors") {
    val input =
      """servic a
        |service any
        |service a {
        |  write b : X
        |  call
        |}
        |data x schema a.proto#
        |rule no reads to x
        |group g {
        |  memb x
        |}
        |  service b
        |}
        |""".stripMargin
    assertEquals(
      errors(Wiremap.parseModel(input)),
      List(
        "wiremap/model.txt:1: column 1: expected `group` or `rule` or a node kind, found `servic a`",
        "wiremap/model.txt:2: column 9: expected a node id, found `any`",
        "wiremap/model.txt:4: the format has no data: remove `: X` from this edge",
        "wiremap/model.txt:5: column 7: expected a space, found the end of the line",
        "wiremap/model.txt:7: the format has no data: remove this `data` line",
        "wiremap/model.txt:8: column 9: expected `edge` or an edge kind, found `reads to x`",
        "wiremap/model.txt:10: column 3: expected `group` or `member`, found `memb x`",
        "wiremap/model.txt:12: an indented line outside a block",
        "wiremap/model.txt:13: `}` closes no block"
      )
    )
  }

  test("a data line and an edge's data are refused, with one problem for each line") {
    val input =
      """service a {
        |  call b : order
        |  write c planned via proxy  :  order, customer
        |  publish d
        |}
        |service b
        |store c
        |channel d
        |
        |data order sensitive pii
        |data customer schema api.yaml#Customer from order
        |data
        |""".stripMargin
    assertEquals(
      errors(Wiremap.parseModel(input)),
      List(
        "wiremap/model.txt:2: the format has no data: remove `: order` from this edge",
        "wiremap/model.txt:3: the format has no data: remove `:  order, customer` from this edge",
        "wiremap/model.txt:10: the format has no data: remove this `data` line",
        "wiremap/model.txt:11: the format has no data: remove this `data` line",
        "wiremap/model.txt:12: the format has no data: remove this `data` line"
      )
    )
    assertEquals(
      errors(Wiremap.parseModel("rule no call carrying any pii\n")),
      List("wiremap/model.txt:1: column 13: expected the end of the line, found ` carrying any pii`")
    )
  }

  test("unclosed blocks, TAB, lone CR and a byte order mark give located errors") {
    assertEquals(
      errors(Wiremap.parseModel("\uFEFFservice a {\n  call b\nservice b\n\tservice c\nservice d\r \nservice e {\n")),
      List(
        "wiremap/model.txt:1: the file starts with a byte order mark",
        "wiremap/model.txt:4: the line contains a TAB",
        "wiremap/model.txt:5: a CR is not followed by LF",
        "wiremap/model.txt:1: the block opened on this line is not closed",
        "wiremap/model.txt:6: the block opened on this line is not closed"
      )
    )
    assertEquals(errors(Wiremap.parseModel("service a\r")), List("wiremap/model.txt:1: a CR is not followed by LF"))
    assertEquals(errors(Wiremap.parseEvidence("service a {\n}\n\r")), List("wiremap/evidence.txt:3: a CR is not followed by LF"))
  }

  test("reserved and malformed ids are rejected") {
    assertEquals(errors(Wiremap.parseModel("group group\n")), List("wiremap/model.txt:1: column 7: expected a group id, found `group`"))
    assertEquals(errors(Wiremap.parseModel("service -a\n")), List("wiremap/model.txt:1: column 9: expected a node id, found `-a`"))
    assertEquals(
      errors(Wiremap.parseModel("service a outside planned\n")),
      List("wiremap/model.txt:1: column 18: expected `{` or the end of the line, found ` planned`")
    )
    assertEquals(
      errors(Wiremap.parseModel("rule no edge from any\n")),
      List("wiremap/model.txt:1: column 22: expected a space, found the end of the line")
    )
  }

  test("malformed evidence lines give located errors") {
    val input =
      """service a
        |service b {
        |  at x |
        |  known |
        |  call c at y
        |  member d at z | s
        |}
        |group g {
        |  call c at y | s
        |}
        |""".stripMargin
    assertEquals(
      errors(Wiremap.parseEvidence(input)),
      List(
        "wiremap/evidence.txt:1: column 10: expected `{`, found the end of the line",
        "wiremap/evidence.txt:3: column 9: expected ` | `, found the end of the line",
        "wiremap/evidence.txt:4: column 10: expected a text, found the end of the line",
        "wiremap/evidence.txt:5: column 14: expected ` | `, found the end of the line",
        "wiremap/evidence.txt:6: column 3: expected `at` or `known` or `on` or an edge kind, found `member d at z | s`",
        "wiremap/evidence.txt:9: column 3: expected `at` or `known` or `member`, found `call c at y | s`"
      )
    )
  }
}
