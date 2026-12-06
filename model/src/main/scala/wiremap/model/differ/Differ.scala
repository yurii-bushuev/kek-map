package wiremap.model
package differ

import wiremap.model.formatter.Formatter

private[model] object Differ {

  def apply(base: Model, head: Model): ModelDiff = ModelDiff(
    nodes = changes(base.nodes, head.nodes)(_.id)(n => (n.kind, n.name, n.tech, n.presence)),
    edges = changes(edges(base), edges(head))(edgeKey)(e => (e.edge.planned, e.edge.via)),
    groups = changes(base.groups, head.groups)(_.id)(g => (g.members.map(_.node).toSet, g.groups.map(_.group).toSet)),
    members = addedRemoved(members(base), members(head))(identity),
    rules = addedRemoved(base.rules, head.rules)(Formatter.rule)
  )

  // The first of several items with one id is the one compared, as the layout and the viewer read a model that doesn't validate.
  private def addedRemoved[A, K](base: List[A], head: List[A])(key: A => K): AddedRemoved[A] = {
    val before = base.distinctBy(key)
    val after  = head.distinctBy(key)
    val had    = before.map(key).toSet
    val kept   = after.map(key).toSet
    AddedRemoved(added = after.filterNot(a => had(key(a))), removed = before.filterNot(a => kept(key(a))))
  }

  private def changes[A, K, V](base: List[A], head: List[A])(key: A => K)(value: A => V): Changes[A] = {
    val both    = addedRemoved(base, head)(key)
    val byKey   = base.distinctBy(key).map(a => key(a) -> a).toMap
    val changed = head.distinctBy(key).flatMap(a => byKey.get(key(a)).filter(b => value(b) != value(a)).map(b => Changed(b, a)))
    Changes(both.added, both.removed, changed)
  }

  def edgeKey(e: EdgeOf): (NodeId, EdgeKind, NodeId) = (e.source, e.edge.kind, e.edge.target)

  def edges(model: Model): List[EdgeOf] = model.nodes.distinctBy(_.id).flatMap(n => n.edges.map(EdgeOf(n.id, _))).distinctBy(edgeKey)

  private def members(model: Model): List[Membership] =
    model.groups.distinctBy(_.id).flatMap(g => g.members.map(m => Membership(g.id, m.node)))
}
