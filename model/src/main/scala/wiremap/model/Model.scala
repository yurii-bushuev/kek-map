package wiremap.model

/**
  * The model file: its nodes with their edges, its groups and rules.
  */
final case class Model(nodes: List[Node], groups: List[Group], rules: List[Rule], trailingComments: List[String])

/**
  * The id of a node.
  */
opaque type NodeId = String

object NodeId {
  def apply(value: String): NodeId         = value
  extension (id: NodeId) def value: String = id
}

/**
  * The id of a group.
  */
opaque type GroupId = String

object GroupId {
  def apply(value: String): GroupId         = value
  extension (id: GroupId) def value: String = id
}

/**
  * The kind of a node, which decides the edges that can reach it.
  */
enum NodeKind(val keyword: String) {
  case Service   extends NodeKind("service")
  case Job       extends NodeKind("job")
  case Store     extends NodeKind("store")
  case Channel   extends NodeKind("channel")
  case External  extends NodeKind("external")
  case Actor     extends NodeKind("actor")
  case Aggregate extends NodeKind("aggregate")
  case Command   extends NodeKind("command")
  case Event     extends NodeKind("event")
  case State     extends NodeKind("state")
}

object NodeKind {

  // The kinds of the model file; the others are of the contexts.
  val Architecture: List[NodeKind] = List(Service, Job, Store, Channel, External, Actor)
}

/**
  * The kind of an edge, which decides the kinds of node it can target.
  */
enum EdgeKind(val keyword: String) {
  case Call    extends EdgeKind("call")
  case Read    extends EdgeKind("read")
  case Write   extends EdgeKind("write")
  case Publish extends EdgeKind("publish")
  case Consume extends EdgeKind("consume")
  case Emit    extends EdgeKind("emit")
  case Trigger extends EdgeKind("trigger")
  case Create  extends EdgeKind("create")
  case In      extends EdgeKind("in")
  case From    extends EdgeKind("from")
  case To      extends EdgeKind("to")
}

object EdgeKind {

  // The kinds of the model file; the others are of the contexts.
  val Architecture: List[EdgeKind] = List(Call, Read, Write, Publish, Consume)

  // The kinds that name a state of the edge's own aggregate, and those of them that the viewer draws from the command or the event back
  // to that state.
  val States: List[EdgeKind] = List(In, From, To)
  val Back: List[EdgeKind]   = List(In, From)
}

/**
  * Whether a node is defined in the repository, marked `outside`, or marked `planned` because it is not built yet.
  */
enum Presence {
  case Built
  case Outside
  case Planned
}

/**
  * A node and the edges it starts.
  */
final case class Node(
  kind: NodeKind,
  id: NodeId,
  name: Option[String],
  tech: Option[String],
  presence: Presence,
  edges: List[Edge],
  comments: List[String],
  closingComments: List[String],
  line: Int
)

/**
  * An edge, written in the block of the node it starts from.
  */
final case class Edge(
  kind: EdgeKind,
  target: NodeId,
  planned: Boolean,
  via: Option[String],
  comments: List[String],
  line: Int
)

/**
  * A group: a named set of nodes that the repository states.
  */
final case class Group(
  id: GroupId,
  members: List[Member],
  groups: List[InnerGroup],
  comments: List[String],
  closingComments: List[String],
  line: Int
)

/**
  * A `member` line of a group.
  */
final case class Member(node: NodeId, comments: List[String], line: Int)

/**
  * A `group` line of a group, naming a group inside it.
  */
final case class InnerGroup(group: GroupId, comments: List[String], line: Int)

/**
  * A rule, which forbids the edges it matches, with `None` for each clause it doesn't have.
  */
final case class Rule(
  kinds: RuleKinds,
  from: Option[::[NodeSelector]],
  to: Option[::[NodeSelector]],
  exceptions: List[RuleException],
  comments: List[String],
  line: Int
)

/**
  * The edge kinds a rule matches: every kind, or the listed ones, where `read` also matches `write`.
  */
enum RuleKinds {
  case AnyEdge
  case Only(kinds: ::[EdgeKind])
}

/**
  * A selector of nodes in a rule: one node, every node of a kind, or the nodes of a group and of the groups inside it.
  */
enum NodeSelector {
  case Id(id: NodeId)
  case OfKind(kind: NodeKind, tech: Option[String])
  case InGroup(group: GroupId)
}

/**
  * An `except` clause of a rule, which allows the edges it matches.
  */
enum RuleException {
  case From(from: ::[NodeSelector], to: Option[::[NodeSelector]])
  case To(to: ::[NodeSelector])
}

/**
  * The evidence file: one block per node and per group.
  */
final case class Evidence(nodes: List[NodeEvidence], groups: List[GroupEvidence], trailingComments: List[String])

/**
  * The evidence block of a node, holding the anchors of the node and of its edges.
  */
final case class NodeEvidence(
  kind: NodeKind,
  id: NodeId,
  own: List[Anchor],
  tech: List[TechAnchor],
  edges: List[EdgeAnchor],
  comments: List[String],
  closingComments: List[String],
  line: Int
)

/**
  * An anchor of what a node is built on.
  */
final case class TechAnchor(tech: String, anchor: Anchor)

/**
  * An anchor of an edge, which the edge's kind and target identify within its node's block.
  */
final case class EdgeAnchor(kind: EdgeKind, target: NodeId, anchor: Anchor)

/**
  * The evidence block of a group, holding the anchors of the group and of its members.
  */
final case class GroupEvidence(
  id: GroupId,
  own: List[Anchor],
  members: List[MemberAnchor],
  comments: List[String],
  closingComments: List[String],
  line: Int
)

/**
  * An anchor of a group's member.
  */
final case class MemberAnchor(node: NodeId, anchor: Anchor)

/**
  * One anchor line, with the comments just before it.
  */
final case class Anchor(proof: Proof, comments: List[String], line: Int)

/**
  * What an anchor says: a snippet that must appear in a file of the repository, or that the proof exists outside it.
  */
enum Proof {
  case At(path: String, snippet: String)
  case Known(text: String)
}
