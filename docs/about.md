---
layout: page
sidebar: false
---

<script setup>
import { VPTeamPage, VPTeamPageTitle, VPTeamMembers } from 'vitepress/theme'

const members = [
  {
    avatar: 'https://github.com/ghostdogpr.png',
    name: 'Pierre Ricadat',
    title: 'Creator and maintainer',
    links: [{ icon: 'github', link: 'https://github.com/ghostdogpr' }],
    sponsor: 'https://github.com/sponsors/ghostdogpr'
  }
]
</script>

<VPTeamPage>
  <VPTeamPageTitle>
    <template #title>About</template>
    <template #lead>Wiremap is built and maintained by one person. See my other projects on the <a href="https://ghostdogpr.github.io/" style="color: var(--vp-c-brand-1); text-decoration: underline;">ghostdogpr stack</a> page, and if you find Wiremap useful, consider sponsoring me.</template>
  </VPTeamPageTitle>
  <VPTeamMembers :members="members" />
</VPTeamPage>

<style>
.VPTeamPage { margin: 24px 0 48px !important; }
.VPTeamPageTitle { padding-top: 24px !important; padding-bottom: 32px !important; }
</style>
