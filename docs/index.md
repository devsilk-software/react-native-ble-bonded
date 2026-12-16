---
layout: home
title: 'Bonded: Bluetooth connections that stay up'
titleTemplate: false
description: 'A React Native BLE library for iOS and Android. Bluetooth Low Energy connections that reconnect by themselves, keep running in the background and come back after the app restarts.'
---

<script setup>
import pkg from '../package.json'
</script>

<div class="bonded-home">

<section class="bonded-hero">
<p class="eyebrow">React Native · Bluetooth Low Energy</p>
<h1>Bluetooth connections<br>that stay up.</h1>
<p class="lead">Bonded reconnects by itself, keeps connections in the background and picks them up after the app restarts. Your app says which device it wants and reads its data.</p>
<div class="bonded-actions">
<a class="primary" href="./guide/getting-started">Get started →</a>
<a href="./guide/install">Install</a>
<a href="https://github.com/devsilk-software/react-native-ble-bonded">GitHub</a>
</div>
<p class="bonded-meta"><span class="version">v{{ pkg.version }}</span> · iOS 16+ · Android 7+ · React Native 0.88+ on the New Architecture</p>
</section>

<section class="bonded-features">
<div>
<p class="eyebrow">01 / Reconnects</p>
<h2>No reconnect code</h2>
<p>After a drop Bonded connects again, discovers the services and switches every notification back on. The same callback keeps firing.</p>
</div>
<div>
<p class="eyebrow">02 / Background</p>
<h2>Survives the background</h2>
<p>Connections stay up while the app is in the background and continue after the system relaunches it. Values that arrive meanwhile wait natively.</p>
</div>
<div>
<p class="eyebrow">03 / Remembers</p>
<h2>Remembers the device</h2>
<p>On the next launch <code>ble.connect()</code> finds it again, with no scan and no ID for your app to store.</p>
</div>
</section>

<section class="bonded-sample">
<div>
<p class="eyebrow">A screen, start to finish</p>
<h2>A heart-rate monitor, live.</h2>
<p>When the strap goes out of range, <code>connectionState</code> turns <code>reconnecting</code>. When it's back, the heart rate continues. Nothing in the screen handles it.</p>
<p><a href="./guide/getting-started">Build it in Getting started →</a></p>
</div>
<div>

```tsx
import { useDevice, useNotifications } from 'react-native-ble-bonded/hooks'

function Monitor({ id }: { id: string }) {
  const device = useDevice(id)
  const { value } = useNotifications(device, '180D', '2A37')

  return (
    <View>
      <Text>{device.connectionState}</Text>
      <Text>{value == null ? '–' : `${heartRate(value)} bpm`}</Text>
    </View>
  )
}
```

</div>
</section>

<section class="bonded-index">
<p class="eyebrow">The guide</p>
<h2>Start with what you need.</h2>
<ul>
<li><a href="./guide/install">Install</a><span>Requirements, the package and the permissions each platform needs.</span></li>
<li><a href="./guide/getting-started">Getting started</a><span>Scan, connect and show a heart rate, in one file.</span></li>
<li><a href="./guide/usage">Using Bonded</a><span>Reads, writes, subscriptions, bonding and errors.</span></li>
<li><a href="./guide/background">In the background</a><span>What survives the background and restarts on each platform, and what doesn't.</span></li>
<li><a href="./guide/status">What's in it</a><span>What 1.0 does and what it doesn't do yet.</span></li>
<li><a href="./glossary">Glossary</a><span>Every term the docs use, defined once.</span></li>
</ul>
</section>

</div>
