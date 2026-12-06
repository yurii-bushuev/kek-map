---
layout: home

hero:
  name: "Wiremap"
  text: "Track your architecture"
  tagline: A map of your system and how it evolves, maintained by an agent.
  image:
    src: /wiremap.svg
    alt: Wiremap
  actions:
    - theme: brand
      text: Get started
      link: /guide/introduction
    - theme: alt
      text: Install
      link: /guide/install

features:
  - title: Written by your agent
    details: The Wiremap skill for Claude Code and Codex reads your code and writes the model.
    link: /guide/first-model
  - title: Backed by evidence
    details: Every node and edge points to the line of code that makes it. <code>wiremap check</code> fails when that line is gone.
    link: /reference/format#evidence-and-anchors
  - title: Architecture rules
    details: Say what must never happen, and <code>check</code> fails on the edge that does it.
    link: /guide/rules
  - title: Review the architecture
    details: A change report for each pull request, and an interactive map of the system.
    link: /guide/changes
---
