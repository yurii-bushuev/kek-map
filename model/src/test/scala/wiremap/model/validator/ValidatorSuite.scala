package wiremap.model
package validator

import java.nio.file.Files

class ValidatorSuite extends munit.FunSuite with Fixture {

  private val baseModel =
    """service a {
      |  call b
      |}
      |service b
      |""".stripMargin

  private val baseEvidence =
    """service a {
      |  at deploy.yaml | a:
      |  call b at src/a.go | b.New()
      |}
      |service b {
      |  at deploy.yaml | b:
      |}
      |""".stripMargin

  private val baseFiles = List("deploy.yaml" -> "a:\nb:\nc:\nd:\n", "src/a.go" -> "b.New()\nc.New()\nd.New()\n")

  private def check(model: String, evidence: String, files: (String, String)*): List[String] =
    problems(model, evidence, (baseFiles ++ files)*)

  private def m(line: Int, message: String) = s"wiremap/model.txt:$line: $message"
  private def e(line: Int, message: String) = s"wiremap/evidence.txt:$line: $message"

  test("the base fixture is valid") {
    assertEquals(check(baseModel, baseEvidence), Nil)
  }

  // Encoding

  test("both files must exist") {
    val root = temporaryDirectory()
    assertEquals(
      Repository.validate(root).map(_.render),
      List("wiremap/model.txt: the file does not exist", "wiremap/evidence.txt: the file does not exist")
    )
  }

  test("wiremap/ and its files are not symbolic links") {
    val linkedDirectory = temporaryDirectory()
    write(linkedDirectory, "metadata/model.txt", baseModel)
    write(linkedDirectory, "metadata/evidence.txt", baseEvidence)
    Files.createSymbolicLink(linkedDirectory.resolve("wiremap"), linkedDirectory.resolve("metadata")): Unit
    assertEquals(
      Repository.validate(linkedDirectory).map(_.render),
      List("wiremap/model.txt: `wiremap/` is a symbolic link", "wiremap/evidence.txt: `wiremap/` is a symbolic link")
    )
    val linkedFile      = repository(baseModel, baseEvidence, baseFiles*)
    write(linkedFile, "metadata/model.txt", baseModel)
    Files.delete(linkedFile.resolve(Wiremap.ModelFile))
    Files.createSymbolicLink(linkedFile.resolve(Wiremap.ModelFile), linkedFile.resolve("metadata/model.txt")): Unit
    assertEquals(Repository.validate(linkedFile).map(_.render), List("wiremap/model.txt: the file is a symbolic link"))
  }

  test("both files must be UTF-8") {
    val root = repository(baseModel, baseEvidence)
    Files.write(root.resolve(Wiremap.ModelFile), "service a\nservice \u00e9\n".getBytes("ISO-8859-1")): Unit
    assertEquals(Repository.validate(root).map(_.render), List(m(2, "the line is not valid UTF-8")))
    Files.write(root.resolve(Wiremap.ModelFile), baseModel.getBytes("UTF-8")): Unit
    Files.write(root.resolve(Wiremap.EvidenceFile), "service a {\n  at deploy.yaml | a:\n  call b at \u00e9\n".getBytes("ISO-8859-1")): Unit
    assertEquals(Repository.validate(root).map(_.render), List(e(3, "the line is not valid UTF-8")))
  }

  test("a syntax error stops every check but the other file's canonical form") {
    assertEquals(
      check("service a {\n  call\n}\nservice a\n", baseEvidence.replace("}\nservice b", "}\n\nservice b")),
      List(
        m(2, "column 7: expected a space, found the end of the line"),
        e(5, "not in canonical form (wiremap fmt fixes it): expected `service b {`")
      )
    )
  }

  // Canonical form

  test("a file that is not in canonical form names the first line that differs") {
    assertEquals(
      check(baseModel.replace("call b", "call  b"), baseEvidence.replace("}\nservice b", "}\n\nservice b")),
      List(
        m(2, "not in canonical form (wiremap fmt fixes it): expected `  call b`"),
        e(5, "not in canonical form (wiremap fmt fixes it): expected `service b {`")
      )
    )
    assertEquals(
      check(baseModel.replace("\n", "\r\n"), baseEvidence),
      List(m(1, "not in canonical form (wiremap fmt fixes it): expected the line to end with LF"))
    )
    assertEquals(
      check(baseModel.stripSuffix("\n"), baseEvidence),
      List(m(4, "not in canonical form (wiremap fmt fixes it): expected the line to end with LF"))
    )
    assertEquals(check(baseModel + "\n", baseEvidence), List(m(5, "not in canonical form (wiremap fmt fixes it): expected the end of the file")))
    assertEquals(
      check(baseModel.replace("service b\n", "service b {\n}\n"), baseEvidence),
      List(m(4, "not in canonical form (wiremap fmt fixes it): expected `service b`"))
    )
  }

  // Namespaces

  test("an id is declared once in each namespace") {
    val model    =
      """service a {
        |  call b
        |}
        |service b
        |store a
        |
        |group a {
        |  member a
        |}
        |group a {
        |  member b
        |}
        |""".stripMargin
    val evidence = baseEvidence + "\ngroup a {\n  at deploy.yaml | a:\n}\n"
    assertEquals(
      check(model, evidence),
      List(
        m(5, "node `a` is already declared on line 1"),
        m(10, "group `a` is already declared on line 7")
      )
    )
  }

  test("every referenced id is declared") {
    val model    =
      """service a {
        |  call b
        |  call c
        |}
        |service b
        |
        |group g {
        |  member a
        |  member d
        |  group h
        |}
        |
        |rule no edge from e, group k to b except to f
        |""".stripMargin
    val evidence =
      """service a {
        |  at deploy.yaml | a:
        |  call b at src/a.go | b.New()
        |  call d at src/a.go | d.New()
        |}
        |service b {
        |  at deploy.yaml | b:
        |}
        |service c {
        |  at deploy.yaml | c:
        |}
        |
        |group g {
        |  at deploy.yaml | a:
        |  member d at deploy.yaml | d:
        |}
        |group h {
        |  at deploy.yaml | b:
        |}
        |""".stripMargin
    assertEquals(
      check(model, evidence),
      List(
        m(3, "undeclared node `c`"),
        m(3, "`a call c` has no anchor in wiremap/evidence.txt"),
        m(9, "undeclared node `d`"),
        m(10, "undeclared group `h`"),
        m(13, "undeclared node `e`"),
        m(13, "undeclared group `k`"),
        m(13, "undeclared node `f`"),
        e(4, "undeclared node `d`"),
        e(9, "undeclared node `c`"),
        e(15, "undeclared node `d`"),
        e(17, "undeclared group `h`")
      )
    )
  }

  test("a list does not repeat an item") {
    val model =
      """service a {
        |  call b
        |}
        |service b
        |
        |rule no consume, consume from a, a except from b, b to any store, any store
        |""".stripMargin
    assertEquals(
      check(model, baseEvidence),
      List(
        m(6, "`consume` is listed twice"),
        m(6, "`a` is listed twice"),
        m(6, "`b` is listed twice"),
        m(6, "`any store` is listed twice")
      )
    )
  }

  // Nodes

  test("an actor is not outside") {
    assertEquals(
      check(baseModel.replace("service b\n", "service b\nactor user outside\n"), baseEvidence),
      List(m(5, "actor `user` cannot be outside"))
    )
  }

  // Planned

  test("an edge to or from a planned node is planned") {
    val model    =
      """service a {
        |  call b
        |  call c
        |  call d planned
        |}
        |service b
        |service c planned {
        |  call b
        |}
        |service d
        |""".stripMargin
    val evidence = baseEvidence + "service c {\n  call b at src/a.go | b.New()\n}\nservice d {\n  at deploy.yaml | d:\n}\n"
    assertEquals(
      check(model, evidence),
      List(
        m(3, "an edge to planned node `c` must be planned"),
        m(3, "`a call c` has no anchor in wiremap/evidence.txt"),
        m(8, "an edge from planned node `c` must be planned")
      )
    )
  }

  test("an edge from a planned node is planned, even when its target is undeclared") {
    val model = baseModel.replace("service b\n", "service b\nservice p planned {\n  call missing\n}\n")
    assertEquals(
      check(model, baseEvidence),
      List(
        m(6, "undeclared node `missing`"),
        m(6, "an edge from planned node `p` must be planned"),
        m(6, "`p call missing` has no anchor in wiremap/evidence.txt")
      )
    )
  }

  test("a planned node or edge has no anchors") {
    val model = "service a {\n  call b planned\n}\nservice b planned\n"
    assertEquals(
      check(model, baseEvidence),
      List(e(3, "`a call b` cannot have anchors: it is planned"), e(6, "`b` cannot have anchors: it is planned"))
    )
  }

  // Edges

  test("an edge's target fits its kind") {
    val model    =
      """service a {
        |  call c
        |  read b
        |  write d
        |  publish b
        |  consume e
        |}
        |service b
        |store c
        |channel d
        |external e outside
        |""".stripMargin
    val evidence =
      """service a {
        |  at deploy.yaml | a:
        |  call c at src/a.go | c.New()
        |  read b at src/a.go | b.New()
        |  write d at src/a.go | d.New()
        |  publish b at src/a.go | b.New()
        |  consume e known | a queue in the console
        |}
        |service b {
        |  at deploy.yaml | b:
        |}
        |store c {
        |  at deploy.yaml | c:
        |}
        |channel d {
        |  at deploy.yaml | d:
        |}
        |""".stripMargin
    assertEquals(
      check(model, evidence),
      List(
        m(2, "a call edge cannot target store `c`"),
        m(3, "a read edge cannot target service `b`"),
        m(4, "a write edge cannot target channel `d`"),
        m(5, "a publish edge cannot target service `b`"),
        m(6, "a consume edge cannot target external `e`")
      )
    )
  }

  test("a name spells its id with capitals added and the id's -, _ and . removed, and needs no anchor") {
    val model    =
      "service a {\n  call b\n}\nservice b\nservice ma-in_v2.x as MaInV2X\nservice ñu as Ñu planned\nexternal pay.api as PayAPI outside\n"
    val evidence = baseEvidence + "service ma-in_v2.x {\n  at deploy.yaml | c:\n}\n"
    assertEquals(check(model, evidence), Nil)
  }

  test("a name is UpperCamelCase and spells its id") {
    val externals                          = List("2fa as 2Fa", "ab-c as Ab-c", "abc as aBC", "abc2 as ABC", "abd as Abc", "abde as Abd", "ae as AéE", "kafka as \u212Aafka")
    val model                              = baseModel.replace("service b\n", "service b\n" + externals.map(n => s"external $n outside\n").mkString)
    def shape(name: String)                = s"the name `$name` is not UpperCamelCase: an uppercase letter, then letters and digits"
    def spelling(name: String, id: String) =
      s"the name `$name` does not spell `$id`: with case ignored, it must equal the id without its `-`, `_` and `.`"
    assertEquals(
      check(model, baseEvidence),
      List(
        m(5, shape("2Fa")),
        m(6, shape("Ab-c")),
        m(7, shape("aBC")),
        m(8, spelling("ABC", "abc2")),
        m(9, spelling("Abc", "abd")),
        m(10, spelling("Abd", "abde")),
        m(11, spelling("AéE", "ae")),
        m(12, spelling("\u212Aafka", "kafka"))
      )
    )
  }

  private def techShape(tech: String) = s"`$tech` is not one lowercase word: a lowercase letter, then lowercase letters and digits, with no version"

  test("a tech is one lowercase word, on a service, a store or a channel, and an external or an actor has none") {
    val model    =
      "service a {\n  call b\n}\nservice b on go\nservice g on c-sharp planned\nservice h on 2go planned\nstore c on Postgres\n" +
        "channel e on kafka outside\nexternal f on rest outside\nactor u on human\n"
    val evidence = baseEvidence.replace("  at deploy.yaml | b:\n", "  at deploy.yaml | b:\n  on go at go.mod | go 1.22\n") +
      "store c {\n  at deploy.yaml | c:\n  on Postgres at deploy.yaml | c:\n}\n"
    assertEquals(
      check(model, evidence, "go.mod" -> "module b\n\ngo 1.22\n"),
      List(
        m(5, techShape("c-sharp")),
        m(6, techShape("2go")),
        m(7, techShape("Postgres")),
        m(9, "external `f` cannot be `on rest`; only services, jobs, stores and channels have `on`"),
        m(10, "actor `u` cannot be `on human`; only services, jobs, stores and channels have `on`")
      )
    )
  }

  test("a tech has one or two anchors that repeat it, and an outside or planned node's tech has none") {
    val model    = "service a {\n  call b\n}\nservice b on go\nservice c on scala\nservice p on go planned\nstore d\nstore s on redis\n" +
      "channel o on kafka outside\n"
    val evidence =
      """service a {
        |  at deploy.yaml | a:
        |  on go at go.mod | go 1.22
        |  call b at src/a.go | b.New()
        |}
        |service b {
        |  at deploy.yaml | b:
        |  on golang at go.mod | go 1.22
        |}
        |service c {
        |  at deploy.yaml | c:
        |}
        |service p {
        |  on go at go.mod | go 1.22
        |}
        |store d {
        |  at deploy.yaml | d:
        |}
        |store s {
        |  known | the cache is in the compose file
        |  on redis at compose.yaml | image: redis:7
        |  on redis known | the cache
        |  on redis at compose.yaml | image: redis
        |  on redis at compose.yaml | image: redis:7
        |}
        |channel o {
        |  on kafka known | the platform's topic
        |}
        |""".stripMargin
    assertEquals(
      check(model, evidence, "go.mod" -> "go 1.22\n", "compose.yaml" -> "image: redis:7\n"),
      List(
        m(4, "`b on go` has no anchor in wiremap/evidence.txt"),
        m(5, "`c on scala` has no anchor in wiremap/evidence.txt"),
        e(3, "`a` has no `on` in the model"),
        e(8, "`b` is on `go` in the model, not `golang`"),
        e(14, "`p on go` cannot have anchors: it is planned"),
        e(23, "`s on redis` has more than two anchors"),
        e(24, "`s on redis` has more than two anchors"),
        e(24, "the same anchor is already on line 21"),
        e(27, "`o on kafka` cannot have anchors: it is outside")
      )
    )
  }

  test("a channel starts no edges, and no edge but a call targets its source") {
    val model    =
      "service a {\n  call a\n  call b\n}\nservice b\nstore c {\n  write c\n}\nchannel d {\n  call b\n  publish d\n}\n"
    val evidence = baseEvidence.replace("  call b at", "  call a at src/a.go | b.New()\n  call b at") +
      "store c {\n  at deploy.yaml | c:\n  write c at src/a.go | c.New()\n}\n" +
      "channel d {\n  at deploy.yaml | d:\n  call b at src/a.go | b.New()\n  publish d at src/a.go | d.New()\n}\n"
    assertEquals(
      check(model, evidence),
      List(
        m(7, "`c` has a write edge to itself; only a call may target its own node"),
        m(10, "channel `d` cannot start edges"),
        m(11, "channel `d` cannot start edges"),
        m(11, "`d` has a publish edge to itself; only a call may target its own node")
      )
    )
  }

  test("only a service calls itself: not an external, and not an actor, which is no call's target") {
    val model    = "service a {\n  call b\n}\nservice b\nexternal e outside {\n  call e\n}\nactor u {\n  call u\n}\n"
    val evidence = baseEvidence + "external e {\n  call e known | a webhook\n}\nactor u {\n  call u known | a person\n}\n"
    assertEquals(
      check(model, evidence),
      List(m(6, "external `e` calls itself; only a service may"), m(9, "a call edge cannot target actor `u`"))
    )
  }

  test("a job starts edges like a service, may have a tech, and is no edge's target, its own included") {
    val model    =
      """service a {
        |  call b
        |  call j
        |}
        |service b
        |job j on sql {
        |  call b
        |  call j
        |  write c
        |  publish d
        |}
        |store c {
        |  read j
        |}
        |channel d
        |
        |rule no write from any job on sql to c except from j
        |""".stripMargin
    val evidence = baseEvidence.replace("  call b at src/a.go | b.New()\n", "  call b at src/a.go | b.New()\n  call j at src/a.go | c.New()\n") +
      """job j {
        |  at deploy.yaml | c:
        |  on sql at deploy.yaml | d:
        |  call b at src/a.go | b.New()
        |  call j at src/a.go | c.New()
        |  write c at src/a.go | c.New()
        |  publish d at src/a.go | d.New()
        |}
        |store c {
        |  at deploy.yaml | c:
        |  read j at src/a.go | d.New()
        |}
        |channel d {
        |  at deploy.yaml | d:
        |}
        |""".stripMargin
    assertEquals(
      check(model, evidence),
      List(m(3, "a call edge cannot target job `j`"), m(8, "a call edge cannot target job `j`"), m(13, "a read edge cannot target job `j`"))
    )
  }

  test("a call to its own node is anchored, planned and checked against rules like any call") {
    val model    = "service a {\n  call a\n  call b\n}\nservice b {\n  call b planned\n}\n"
    assertEquals(check(model, baseEvidence), List(m(2, "`a call a` has no anchor in wiremap/evidence.txt")))
    val anchored = baseEvidence.replace("  call b at", "  call a at src/a.go | b.New()\n  call b at")
    assertEquals(check(model, anchored), Nil)
    assertEquals(
      check(model + "\nrule no call from a to a\n", anchored),
      List(m(2, "a call a breaks `rule no call from a to a` (line 9)\n  at src/a.go | b.New() (wiremap/evidence.txt:3)"))
    )
  }

  test("a node has one edge per kind and target, and never a read and a write to one store") {
    val model    = "service a {\n  call b\n  call b\n  read c\n  write c\n}\nservice b\nstore c\n"
    val evidence = baseEvidence.replace("}\nservice b", "  read c at src/a.go | c.New()\n  write c at src/a.go | c.New()\n}\nservice b") +
      "store c {\n  at deploy.yaml | c:\n}\n"
    assertEquals(
      check(model, evidence),
      List(m(3, "`a` already has a call edge to `b` on line 2"), m(5, "`a` both reads and writes `c`; a write also reads"))
    )
  }

  // Via

  test("a via is not a node") {
    assertEquals(check(baseModel.replace("call b", "call b via b"), baseEvidence), List(m(2, "via `b` is a node")))
    assertEquals(check(baseModel.replace("call b", "call b via gateway"), baseEvidence), Nil)
  }

  // Groups

  private def withGroups(groups: String): String  = baseModel + "\n" + groups
  private def groupEvidence(ids: String*): String =
    baseEvidence + "\n" + ids.map(id => s"group $id {\n  at deploy.yaml | a:\n}\n").mkString

  test("a group lists each member and inner group once") {
    val groups = "group g {\n  member a\n  member a\n  group h\n  group h\n}\ngroup h {\n  member b\n}\n"
    assertEquals(
      check(withGroups(groups), groupEvidence("g", "h")),
      List(m(8, "member `a` is already listed on line 7"), m(10, "group `h` is already listed on line 9"))
    )
  }

  test("a group is not inside itself") {
    val groups = "group g {\n  member a\n  group h\n}\ngroup h {\n  member b\n  group g\n}\n"
    assertEquals(
      check(withGroups(groups), groupEvidence("g", "h")),
      List(m(6, "group `g` is inside itself"), m(10, "group `h` is inside itself"))
    )
  }

  test("a group has at least one node") {
    val groups = "group empty\ngroup outer {\n  group empty\n}\n"
    assertEquals(
      check(withGroups(groups), groupEvidence("empty", "outer")),
      List(m(6, "group `empty` has no nodes"), m(7, "group `outer` has no nodes"))
    )
  }

  test("groups shared by many parents are expanded once") {
    val levels                       = 30
    def id(level: Int, side: String) = f"l$level%02d$side"
    val inner                        = (0 until levels - 1).flatMap { level =>
      List("a", "b").map(side => s"group ${id(level, side)} {\n  group ${id(level + 1, "a")}\n  group ${id(level + 1, "b")}\n}\n")
    }
    val leaves                       = s"group ${id(levels - 1, "a")} {\n  member a\n}\ngroup ${id(levels - 1, "b")} {\n  member b\n}\n"
    val ids                          = (0 until levels).flatMap(level => List(id(level, "a"), id(level, "b")))
    val model                        = withGroups(inner.mkString + leaves)
    assertEquals(check(model, groupEvidence(ids*)), Nil)
  }

  test("a member of a group is not also a node of a group inside it") {
    val groups = "group inner {\n  member a\n}\ngroup middle {\n  group inner\n}\ngroup outer {\n  member a\n  member b\n  group middle\n}\n"
    assertEquals(
      check(withGroups(groups), groupEvidence("inner", "middle", "outer")),
      List(m(13, "`a` is a member of `outer` and also a node of the group `middle` inside it"))
    )
  }

  // Rules

  test("a rule's kinds don't list read with write, and a list of every kind is written edge") {
    val rules = "\nrule no call, read, publish, consume from b\nrule no read, write from b\n"
    assertEquals(
      check(baseModel + rules, baseEvidence),
      List(m(6, "a rule that matches every kind must be written `edge`"), m(7, "a rule cannot list both read and write; read also matches writes"))
    )
  }

  test("a rule's except clauses differ") {
    val rules = "\nrule no call from a except from a, b to b except from a, b to b except to b\n"
    assertEquals(check(baseModel + rules, baseEvidence), List(m(6, "the clause `except from a, b to b` repeats another one")))
  }

  private val ruleModel =
    """service a {
      |  call api.pay.example.com
      |  call b planned
      |  write c
      |}
      |service b
      |store c
      |store d
      |external api.pay.example.com outside
      |
      |group inner {
      |  member c
      |}
      |group outer {
      |  member d
      |  group inner
      |}
      |""".stripMargin

  private val ruleEvidence =
    """service a {
      |  at deploy.yaml | a:
      |  call api.pay.example.com known | the endpoint is set in the console
      |  write c at src/a.go | c.New()
      |  write c known | the grant is made by the platform team
      |}
      |service b {
      |  at deploy.yaml | b:
      |}
      |store c {
      |  at deploy.yaml | c:
      |}
      |store d {
      |  at deploy.yaml | d:
      |}
      |
      |group inner {
      |  at deploy.yaml | c:
      |}
      |group outer {
      |  at deploy.yaml | d:
      |}
      |""".stripMargin

  private def rules(lines: String*): List[String] = check(ruleModel + "\n" + lines.sorted.mkString("\n") + "\n", ruleEvidence)

  test("a rule passes when no edge breaks it") {
    assertEquals(
      rules(
        "rule no call to any external except from a",
        "rule no write from b",
        "rule no edge to group outer except from a",
        "rule no consume"
      ),
      Nil
    )
  }

  test("read in a rule matches writes, through nested groups, with the edge's anchors") {
    assertEquals(
      rules("rule no read to group outer"),
      List(
        m(
          4,
          "a write c breaks `rule no read to group outer` (line 19)\n  at src/a.go | c.New() (wiremap/evidence.txt:4)\n  known | the grant is made by the platform team (wiremap/evidence.txt:5)"
        )
      )
    )
  }

  test("write in a rule doesn't match reads") {
    val model = ruleModel.replace("write c", "read c")
    assertEquals(check(model + "\nrule no write to c\n", ruleEvidence.replace("write c", "read c")), Nil)
  }

  test("a rule selects by kind and target, and planned edges count") {
    assertEquals(
      rules("rule no call to any service", "rule no edge from a except to b, c"),
      List(
        m(
          2,
          "a call api.pay.example.com breaks `rule no edge from a except to b, c` (line 20)\n  known | the endpoint is set in the console (wiremap/evidence.txt:3)"
        ),
        m(3, "a call b breaks `rule no call to any service` (line 19)\n  planned, no anchors")
      )
    )
  }

  test("violations are the edges check reports as breaking rules, found from the model alone, rule by rule") {
    val lines = List("rule no call to any service", "rule no edge from a except to b, c", "rule no read to group outer")
    val model = Wiremap.parseModel(ruleModel + "\n" + lines.mkString("\n") + "\n").fold(p => fail(p.toString), identity)
    assertEquals(
      Wiremap.violations(model).map(v => s"${v.source.value} ${v.edge.kind.keyword} ${v.edge.target.value} / ${Wiremap.formatRule(v.rule)}"),
      List(
        "a call b / rule no call to any service",
        "a call api.pay.example.com / rule no edge from a except to b, c",
        "a write c / rule no read to group outer"
      )
    )
  }

  test("a rule selects services, stores and channels by their tech") {
    val model    =
      ruleModel.replace("service a {", "service a on go {").replace("store c\n", "store c on postgres\n").replace("store d\n", "store d on redis\n")
    val evidence = List("service a" -> "go", "store c" -> "postgres", "store d" -> "redis").foldLeft(ruleEvidence) { case (text, (node, tech)) =>
      val id = node.split(' ').last
      text.replace(s"$node {\n  at deploy.yaml | $id:\n", s"$node {\n  at deploy.yaml | $id:\n  on $tech known | the image\n")
    }
    val lines    = List(
      "rule no edge from any service on scala",
      "rule no edge to any actor on human",
      "rule no read to any store on postgres except from any service on python",
      "rule no write to any store on Postgres",
      "rule no write to any store on redis",
      "rule no write from any service on go to any store on postgres except to any store on postgres"
    )
    assertEquals(
      check(model + "\n" + lines.sorted.mkString("\n") + "\n", evidence),
      List(
        m(
          4,
          "a write c breaks `rule no read to any store on postgres except from any service on python` (line 21)\n  at src/a.go | c.New() (wiremap/evidence.txt:5)\n  known | the grant is made by the platform team (wiremap/evidence.txt:6)"
        ),
        m(20, "`any actor on human` selects nothing; only services, jobs, stores and channels have `on`"),
        m(23, techShape("Postgres"))
      )
    )
  }

  test("any one except clause is enough, a to clause included") {
    assertEquals(
      rules("rule no edge from a except from b except to c"),
      List(
        m(
          2,
          "a call api.pay.example.com breaks `rule no edge from a except from b except to c` (line 19)\n  known | the endpoint is set in the console (wiremap/evidence.txt:3)"
        ),
        m(3, "a call b breaks `rule no edge from a except from b except to c` (line 19)\n  planned, no anchors")
      )
    )
  }

  test("an except clause with both parts needs both to match") {
    assertEquals(
      rules("rule no edge from a except from a to b"),
      List(
        m(
          2,
          "a call api.pay.example.com breaks `rule no edge from a except from a to b` (line 19)\n  known | the endpoint is set in the console (wiremap/evidence.txt:3)"
        ),
        m(
          4,
          "a write c breaks `rule no edge from a except from a to b` (line 19)\n  at src/a.go | c.New() (wiremap/evidence.txt:4)\n  known | the grant is made by the platform team (wiremap/evidence.txt:5)"
        )
      )
    )
  }

  // Evidence

  test("a node block has its node's kind, and a node or group has one block") {
    val evidence = baseEvidence.replace("  at deploy.yaml | b:", "  at src/a.go | b.New()") +
      "store b {\n  at deploy.yaml | b:\n}\n\ngroup g {\n  at deploy.yaml | a:\n}\ngroup g {\n  at deploy.yaml | b:\n}\n"
    val model    = withGroups("group g {\n  member a\n}\n")
    assertEquals(
      check(model, evidence),
      List(
        e(8, "`b` is a service in the model, not a store"),
        e(8, "`b` already has a block on line 5"),
        e(15, "group `g` already has a block on line 12")
      )
    )
  }

  test("an edge anchor names an edge of its node, and a member anchor a member of its group") {
    val model    = withGroups("group g {\n  member a\n}\n")
    val evidence = baseEvidence.replace("b.New()\n", "b.New()\n  read b at src/a.go | b.New()\n") +
      "\ngroup g {\n  member a at deploy.yaml | a:\n  member b at deploy.yaml | b:\n}\n"
    assertEquals(check(model, evidence), List(e(4, "`a` has no read edge to `b`"), e(12, "`b` is not a member of group `g`")))
  }

  test("a node of the repository has one or two anchors of its own, and an outside node or actor none") {
    val model    = baseModel.replace("service b\n", "service b\nservice c\nexternal x outside\nactor user\n")
    val evidence = baseEvidence.replace("  at deploy.yaml | a:\n", "  at deploy.yaml | a:\n  at deploy.yaml | b:\n  at deploy.yaml | c:\n") +
      "external x {\n  at deploy.yaml | a:\n}\nactor user {\n  known | the users\n}\n"
    assertEquals(
      check(model, evidence),
      List(
        m(5, "`c` has no anchor in wiremap/evidence.txt"),
        e(4, "`a` has more than two anchors"),
        e(11, "`x` cannot have anchors: it is outside"),
        e(14, "`user` cannot have anchors: it is an actor")
      )
    )
  }

  test("an edge has one or two anchors, at and known mixed") {
    val model    = "service a {\n  call b\n  call c\n  call d\n}\nservice b\nservice c\nservice d\n"
    val evidence =
      """service a {
        |  at deploy.yaml | a:
        |  call b at src/a.go | b.New()
        |  call b known | in the console
        |  call c at src/a.go | c.New()
        |  call c at src/a.go | b.New()
        |  call c known | in the console
        |}
        |service b {
        |  at deploy.yaml | b:
        |}
        |service c {
        |  at deploy.yaml | c:
        |}
        |service d {
        |  at deploy.yaml | d:
        |}
        |""".stripMargin
    assertEquals(check(model, evidence), List(m(4, "`a call d` has no anchor in wiremap/evidence.txt"), e(7, "`a call c` has more than two anchors")))
  }

  test("a group has an anchor of its own, or one per member that is not planned") {
    val model    =
      withGroups("group bare {\n  member a\n}\ngroup listed {\n  member a\n  member b\n  member p\n}\ngroup own {\n  member a\n  member p\n}\n")
        .replace("service b\n", "service b\nservice p planned\n")
    val evidence =
      baseEvidence + "\ngroup listed {\n  member a at deploy.yaml | a:\n  member p at deploy.yaml | b:\n}\ngroup own {\n  known | the team page\n  member a at deploy.yaml | a:\n}\n"
    assertEquals(
      check(model, evidence),
      List(
        m(8, "member `a` of group `bare` has no member anchor, and the group has no anchor of its own"),
        m(12, "member `b` of group `listed` has no member anchor, and the group has no anchor of its own"),
        e(11, "planned member `p` cannot have a member anchor")
      )
    )
  }

  test("every group has at least one anchor, and an anchor for a nonmember or a planned member doesn't count") {
    val model   = withGroups("group inner {\n  member a\n}\ngroup outer {\n  group inner\n}\n")
    assertEquals(check(model, groupEvidence("inner")), List(m(9, "group `outer` has no anchor in wiremap/evidence.txt")))
    assertEquals(
      check(model, groupEvidence("inner") + "group outer {\n  member b known | the team page\n}\n"),
      List(m(9, "group `outer` has no anchor in wiremap/evidence.txt"), e(13, "`b` is not a member of group `outer`"))
    )
    val planned = withGroups("group future {\n  member p\n}\n").replace("service b\n", "service b\nservice p planned\n")
    assertEquals(
      check(planned, baseEvidence + "\ngroup future {\n  member p known | the team page\n}\n"),
      List(m(7, "group `future` has no anchor in wiremap/evidence.txt"), e(10, "planned member `p` cannot have a member anchor"))
    )
  }

  test("an anchor appears once for the same node, edge, group or member") {
    val model    = withGroups("group g {\n  member a\n}\ngroup h {\n  member b\n}\n")
    val evidence =
      """service a {
        |  at deploy.yaml | a:
        |  call b at src/a.go | b.New()
        |  call b at src/a.go | b.New()
        |}
        |service b {
        |  at deploy.yaml | b:
        |  at deploy.yaml | b:
        |}
        |
        |group g {
        |  at deploy.yaml | a:
        |  at deploy.yaml | a:
        |}
        |group h {
        |  member b at deploy.yaml | b:
        |  member b at deploy.yaml | b:
        |}
        |""".stripMargin
    assertEquals(
      check(model, evidence),
      List(
        e(4, "the same anchor is already on line 3"),
        e(8, "the same anchor is already on line 7"),
        e(13, "the same anchor is already on line 12"),
        e(17, "the same anchor is already on line 16")
      )
    )
  }

  // Anchors

  test("an anchor's path uses /, has no empty, . or .. segment, and is not inside wiremap/") {
    val evidence = baseEvidence.replace(
      "  at deploy.yaml | b:\n",
      "  at /deploy.yaml | b:\n  at deploy\\b.yaml | b:\n  at ./deploy.yaml | b:\n  at src//a.go | b:\n  at wiremap/model.txt | b\n"
    )
    // In a directory with nothing above it, so that no `.git` above the temporary directory is the git root.
    val root     = repositoryIn(detachedDirectory(), baseModel, evidence, baseFiles*)
    assertEquals(
      Repository.validate(root).map(_.render),
      List(
        e(6, "`/deploy.yaml` starts with /, but no directory at or above the repository root holds .git\n  at /deploy.yaml | b:"),
        e(7, "`deploy\\b.yaml` must use / as its separator\n  at deploy\\b.yaml | b:"),
        e(8, "`b` has more than two anchors"),
        e(8, "`./deploy.yaml` has an empty, . or .. segment\n  at ./deploy.yaml | b:"),
        e(9, "`b` has more than two anchors"),
        e(9, "`src//a.go` has an empty, . or .. segment\n  at src//a.go | b:"),
        e(10, "`b` has more than two anchors"),
        e(10, "`wiremap/model.txt` is inside wiremap/\n  at wiremap/model.txt | b")
      )
    )
  }

  test("an anchor holds when its file is a regular file at exactly its path and contains the snippet, else its text follows the problem") {
    val evidence = baseEvidence
      .replace("  at deploy.yaml | b:\n", "  at Deploy.yaml | b:\n  at src | b:\n")
      .replace("call b at src/a.go | b.New()", "call b at src/link.go | b.New()")
    val root     = repository(baseModel, evidence, baseFiles*)
    Files.createSymbolicLink(root.resolve("src/link.go"), root.resolve("src/a.go")): Unit
    assertEquals(
      Repository.validate(root).map(_.render),
      List(
        e(3, "`src/link.go` goes through a symbolic link\n  at src/link.go | b.New()"),
        e(6, "`Deploy.yaml` does not exist\n  at Deploy.yaml | b:"),
        e(7, "`src` is not a regular file\n  at src | b:")
      )
    )
    assertEquals(
      check(baseModel, baseEvidence.replace("b.New()", "b.Old()")),
      List(e(3, "the snippet does not appear in `src/a.go`\n  at src/a.go | b.Old()"))
    )
  }

  test("a symbolic link above the repository root is followed, and one in a directory segment is not") {
    val root = repository(baseModel, baseEvidence.replace("call b at src/a.go", "call b at lnk/a.go"), baseFiles*)
    Files.createSymbolicLink(root.resolve("lnk"), root.resolve("src")): Unit
    val link = temporaryDirectory().resolve("repository")
    Files.createSymbolicLink(link, root): Unit
    assertEquals(Repository.validate(link).map(_.render), List(e(3, "`lnk/a.go` goes through a symbolic link\n  at lnk/a.go | b.New()")))
  }

  // A git repository at `git`, holding the files given, with the model of `root` inside it.
  private def gitRepository(root: String, model: String, evidence: String, files: (String, String)*): java.nio.file.Path =
    gitRepositoryIn(temporaryDirectory(), root, model, evidence, files*)

  private def gitRepositoryIn(
    git: java.nio.file.Path,
    root: String,
    model: String,
    evidence: String,
    files: (String, String)*
  ): java.nio.file.Path = {
    Files.createDirectory(git.resolve(".git")): Unit
    write(git, s"$root/${Wiremap.ModelFile}", model)
    write(git, s"$root/${Wiremap.EvidenceFile}", evidence)
    files.foreach((path, content) => write(git, path, content))
    git
  }

  test("a path that starts with / is relative to the git root, the nearest directory at or above the repository root that holds .git") {
    val model    = baseModel
    val evidence = baseEvidence.replace("call b at src/a.go | b.New()", "call b at /shared/client.go | b.New()")
    val files    = List("services/a/deploy.yaml" -> "a:\nb:\n", "shared/client.go" -> "b.New()\n")
    // With nothing above it, so that once its .git is removed no .git above the temporary directory takes its place.
    val git      = gitRepositoryIn(detachedDirectory(), "services/a", model, evidence, files*)
    assertEquals(Repository.validate(git.resolve("services/a")).map(_.render), Nil)
    // A worktree's .git is a file.
    Files.delete(git.resolve(".git"))
    Files.write(git.resolve(".git"), "gitdir: /elsewhere\n".getBytes("UTF-8")): Unit
    assertEquals(Repository.validate(git.resolve("services/a")).map(_.render), Nil)
    Files.delete(git.resolve(".git"))
    assertEquals(
      Repository.validate(git.resolve("services/a")).map(_.render),
      List(
        e(3, "`/shared/client.go` starts with /, but no directory at or above the repository root holds .git\n  at /shared/client.go | b.New()")
      )
    )
  }

  test("a path from the git root has no empty, . or .. segment, is not inside the model's wiremap/ and goes through no symbolic link") {
    val evidence = baseEvidence.replace(
      "  at deploy.yaml | b:\n",
      "  at //deploy.yaml | b:\n  at /services/../deploy.yaml | b:\n  at /services/a/wiremap/model.txt | b\n  at /lnk/deploy.yaml | b:\n"
    )
    val git      = gitRepository("services/a", baseModel, evidence, "services/a/deploy.yaml" -> "a:\nb:\n", "services/a/src/a.go" -> "b.New()\n")
    Files.createSymbolicLink(git.resolve("lnk"), git.resolve("services/a")): Unit
    assertEquals(
      Repository.validate(git.resolve("services/a")).map(_.render),
      List(
        e(6, "`//deploy.yaml` has an empty, . or .. segment\n  at //deploy.yaml | b:"),
        e(7, "`/services/../deploy.yaml` has an empty, . or .. segment\n  at /services/../deploy.yaml | b:"),
        e(8, "`b` has more than two anchors"),
        e(8, "`/services/a/wiremap/model.txt` is inside the model's wiremap/\n  at /services/a/wiremap/model.txt | b"),
        e(9, "`b` has more than two anchors"),
        e(9, "`/lnk/deploy.yaml` goes through a symbolic link\n  at /lnk/deploy.yaml | b:")
      )
    )
  }

  test("in a model of one service of a monorepo, a neighbour is an outside node whose edges are anchored at its own wiring from the git root") {
    val model    =
      """service billing
        |service orders outside {
        |  call billing
        |}
        |""".stripMargin
    val evidence =
      """service billing {
        |  at deploy.yaml | billing:
        |}
        |service orders {
        |  call billing at /services/orders/main.go | billing.NewClient(cfg.BillingAddr)
        |}
        |""".stripMargin
    val files    = List("services/billing/deploy.yaml" -> "billing:\n", "services/orders/main.go" -> "client := billing.NewClient(cfg.BillingAddr)\n")
    val git      = gitRepository("services/billing", model, evidence, files*)
    assertEquals(Repository.validate(git.resolve("services/billing")).map(_.render), Nil)
    write(git, "services/orders/main.go", "client := billing.Dial(cfg.BillingAddr)\n")
    assertEquals(
      Repository.validate(git.resolve("services/billing")).map(_.render),
      List(e(5, "the snippet does not appear in `/services/orders/main.go`\n  at /services/orders/main.go | billing.NewClient(cfg.BillingAddr)"))
    )
  }
}
