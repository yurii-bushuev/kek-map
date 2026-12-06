package wiremap.model

import wiremap.model.differ.Differ
import wiremap.model.formatter.Formatter
import wiremap.model.parser.{Lexer, Parser}
import wiremap.model.reporter.Reporter
import wiremap.model.validator.Rules

/**
  * Parses, formats, validates and compares models, as `skills/wiremap/format.md` describes them.
  */
object Wiremap {

  val ModelFile: String = "wiremap/model.txt"

  val EvidenceFile: String = "wiremap/evidence.txt"

  def parseModel(text: String): Either[List[Problem], Model] =
    Lexer.parse(ModelFile, text, Parser.modelTop).map { (elements, trailing) =>
      val nodes  = List.newBuilder[Node]
      val groups = List.newBuilder[Group]
      val rules  = List.newBuilder[Rule]
      elements.foreach {
        case n: Node  => nodes += n
        case g: Group => groups += g
        case r: Rule  => rules += r
      }
      Model(nodes.result(), groups.result(), rules.result(), trailing)
    }

  def parseEvidence(text: String): Either[List[Problem], Evidence] =
    Lexer.parse(EvidenceFile, text, Parser.evidenceTop).map { (elements, trailing) =>
      val (nodes, groups) = elements.partitionMap {
        case n: NodeEvidence  => Left(n)
        case g: GroupEvidence => Right(g)
      }
      Evidence(nodes, groups, trailing)
    }

  def formatModel(model: Model): String = Formatter.model(model)

  def formatEvidence(evidence: Evidence): String = Formatter.evidence(evidence)

  def formatRule(rule: Rule): String = Formatter.rule(rule)

  def diff(base: Model, head: Model): ModelDiff = Differ(base, head)

  def report(base: Model, baseEvidence: Evidence, head: Model, headEvidence: Evidence): String =
    Reporter(base, baseEvidence, head, headEvidence)

  // The edges that break the model's rules, found from the model alone, as `validate` reports them, without the evidence or the repository.
  def violations(model: Model): List[Violation] = Rules(model).violations
}

/**
  * A violation of the format, in a file relative to the repository root and on a line when there is one.
  */
final case class Problem(file: String, line: Option[Int], message: String) {

  def render: String = line match {
    case Some(n) => s"$file:$n: $message"
    case None    => s"$file: $message"
  }
}

/**
  * An edge that breaks a rule of its model.
  */
final case class Violation(rule: Rule, source: NodeId, edge: Edge)
