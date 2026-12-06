package wiremap.cli.viewer

import scala.collection.mutable

/**
  * Places variables on a line as close as it can to where each wants to be, weighted, while every constraint `x(right) - x(left) >= gap`
  * holds. This is the block-merging pass of the VPSC algorithm (Dwyer, Marriott and Stuckey, "Fast node overlap removal", 2005), followed
  * by a forward pass that guarantees the constraints even where merging alone would leave one broken by rounding.
  */
object Separation {

  final case class Constraint(left: Int, right: Int, gap: Double)

  // A variable: where it wants to be, and how much that counts against the others.
  final case class Variable(desired: Double, weight: Double)

  // The positions, one per variable. Constraints should not form a cycle: the variables on one, and those that follow it, are taken in
  // index order, and a constraint against that order is ignored.
  def solve(variables: IndexedSeq[Variable], constraints: Seq[Constraint]): IndexedSeq[Double] = {
    val n       = variables.length
    val desired = variables.map(_.desired)
    val weight  = variables.map(_.weight)
    val valid   = constraints.filter(c => c.left != c.right && c.left >= 0 && c.right >= 0 && c.left < n && c.right < n).toArray
    val order   = topological(n, valid)
    val rank    = new Array[Int](n)
    order.zipWithIndex.foreach((v, i) => rank(v) = i)
    val in      = Array.fill(n)(mutable.ArrayBuffer.empty[Constraint])
    valid.foreach(c => if (rank(c.left) < rank(c.right)) in(c.right) += c)

    // Each variable sits at its block's position plus its offset; a block's position is the weighted optimum of its variables.
    val block                    = Array.tabulate(n)(identity)
    val offset                   = new Array[Double](n)
    val members                  = Array.tabulate(n)(v => mutable.ArrayBuffer(v))
    val wsum                     = Array.tabulate(n)(v => weight(v))
    val wdsum                    = Array.tabulate(n)(v => weight(v) * desired(v))
    def position(b: Int): Double = wdsum(b) / wsum(b)
    def x(v: Int): Double        = position(block(v)) + offset(v)

    order.foreach { v =>
      var merging = true
      while (merging) {
        val b     = block(v)
        var worst = Option.empty[Constraint]
        var most  = 1e-9
        members(b).foreach { u =>
          in(u).foreach { c =>
            if (block(c.left) != b) {
              val violation = x(c.left) + c.gap - x(c.right)
              if (violation > most) {
                most = violation
                worst = Some(c)
              }
            }
          }
        }
        worst match {
          case None    => merging = false
          case Some(c) =>
            // Move the right block's variables into the left block, so that the constraint holds with equality.
            val left  = block(c.left)
            val shift = offset(c.left) + c.gap - offset(c.right)
            members(b).foreach { u =>
              offset(u) += shift
              block(u) = left
              wdsum(left) += weight(u) * (desired(u) - offset(u))
            }
            wsum(left) += wsum(b)
            members(left) ++= members(b)
            members(b).clear()
        }
      }
    }

    val result = Array.tabulate(n)(x)
    order.foreach(v => in(v).foreach(c => result(v) = result(v).max(result(c.left) + c.gap)))
    result.toIndexedSeq
  }

  // The variables on a cycle of constraints, which `solve` could not all honour: those of a strongly connected component of more than one
  // variable, and those constrained against themselves.
  def circular(count: Int, constraints: Seq[Constraint]): Set[Int] = {
    val n         = count.max(0)
    val valid     = constraints.filter(c => c.left >= 0 && c.right >= 0 && c.left < n && c.right < n)
    val out       = Array.fill(n)(mutable.ArrayBuffer.empty[Int])
    val in        = Array.fill(n)(mutable.ArrayBuffer.empty[Int])
    valid.foreach { c =>
      out(c.left) += c.right
      in(c.right) += c.left
    }
    // Kosaraju: the order in which a depth-first walk finishes, then the components of the reversed graph in reverse of that order.
    val seen      = new Array[Boolean](n)
    val finished  = mutable.ArrayBuffer.empty[Int]
    (0 until n).foreach { s =>
      if (!seen(s)) {
        seen(s) = true
        val stack = mutable.Stack((s, 0))
        while (stack.nonEmpty) {
          val (v, i) = stack.pop()
          out(v).lift(i) match {
            case Some(w) =>
              stack.push((v, i + 1))
              if (!seen(w)) {
                seen(w) = true
                stack.push((w, 0))
              }
            case None    => finished += v
          }
        }
      }
    }
    val component = Array.fill(n)(-1)
    val sizes     = mutable.ArrayBuffer.empty[Int]
    finished.reverseIterator.foreach { s =>
      if (component(s) < 0) {
        val c     = sizes.size
        var size  = 0
        val stack = mutable.Stack(s)
        component(s) = c
        while (stack.nonEmpty) {
          val v = stack.pop()
          size += 1
          in(v).foreach { w =>
            if (component(w) < 0) {
              component(w) = c
              stack.push(w)
            }
          }
        }
        sizes += size
      }
    }
    (0 until n).filter(v => sizes.lift(component(v)).exists(_ > 1)).toSet ++ valid.filter(c => c.left == c.right).map(_.left)
  }

  // Kahn's algorithm, taking the lowest index first; variables on a cycle come last, in index order.
  private def topological(n: Int, constraints: Array[Constraint]): Array[Int] = {
    val out    = Array.fill(n)(mutable.ArrayBuffer.empty[Int])
    val degree = new Array[Int](n)
    constraints.foreach { c =>
      out(c.left) += c.right
      degree(c.right) += 1
    }
    val ready  = mutable.PriorityQueue.empty[Int](using Ordering.Int.reverse)
    (0 until n).foreach(v => if (degree(v) == 0) ready.enqueue(v))
    val result = mutable.ArrayBuffer.empty[Int]
    val done   = new Array[Boolean](n)
    while (ready.nonEmpty) {
      val v = ready.dequeue()
      result += v
      done(v) = true
      out(v).foreach { w =>
        degree(w) -= 1
        if (degree(w) == 0) ready.enqueue(w)
      }
    }
    (result ++ (0 until n).filterNot(done)).toArray
  }
}
