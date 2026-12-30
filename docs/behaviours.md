# Behaviours

Every behaviour Bonded promises, named once (decision A3). Each one has a test with exactly this name on iOS (a
Swift Testing display name) and on Android (a Kotest `then`, or `test` for an architecture rule). A behaviour that
exists on one platform only says so after a dash. `yarn check:behaviours` fails when a listed behaviour has no test
on a platform it applies to, or when a test's name isn't listed here.

Name a behaviour for what the user of Bonded can rely on, in plain words, not for how it's built.

## bluetoothState

- reports the radio's current state
- maps every platform state to an adapter state
- reports the current state first, then each change
- suppresses repeated states
- reports the state after asking to turn Bluetooth on

## permissions

- reports the permission status without asking
- reports the status the user chose after asking
- maps every platform authorization to a permission status
- reports the current status first, then each change
- suppresses repeated statuses
- reports blocked only after the app has asked before — Android only
- asks for scan and connect permissions from Android 12, location before — Android only

## scanning

- reports each device found with its advertisement
- reports each device once unless duplicates are allowed
- reports only devices whose name matches the filter
- splits the company ID off the manufacturer data
- includes the full advertisement only when asked
- stops the scan after the timeout
- replaces a running scan when a new one starts
- refuses to scan while Bluetooth is off or without permission
- refuses an unfiltered scan in the background
- pauses an unfiltered scan in the background and resumes it in the foreground
- reports a failure when Bluetooth goes off during a scan
- publishes when a scan starts and stops
- expands short service UUIDs to their full form
- spaces scan starts to stay within Android's limit — Android only

## companion

- associates a device through Android's dialog, and at once when it already is — Android only
- asks Android again to wake the app for a device that's already associated — Android only
- shows one association dialog at a time — Android only
- reports that the user didn't allow the association — Android only
- ends a device's association, and does nothing when there's none — Android only
- ends the association of a device the app forgets — Android only

## connection

- connects and discovers the device's services
- reports connecting, then connected once services are discovered
- resolves at once when already connected
- shares one attempt when connect is called again while connecting
- gives up after the timeout
- cancels a connection attempt when disconnect is called
- disconnects when asked and reports it as requested
- disconnects a device that finished connecting after disconnect was called
- connects again only after a disconnect still under way has finished
- reports why the device disconnected
- reports each device's current state first, then each change
- retries transient failures, first directly, then waiting for the device
- fails at once on an error that won't pass on its own
- refuses to connect while Bluetooth is off or without permission
- keeps waiting for the device while Bluetooth is off
- refuses to read services while not connected
- lists the devices connected to the phone by any app
- refuses to list system-connected devices while Bluetooth is off or without permission
- lists descriptors only when asked
- refuses to set the connection priority while not connected — Android only
- asks Android for the priority the app chose — Android only
- reports when Android refuses the priority — Android only
- connects again by itself after a drop
- doesn't connect again when the app turned reconnecting off
- stops reconnecting when disconnect is called
- stops reconnecting after its timeout and keeps why the connection dropped
- stops reconnecting when the device removed its bond
- keeps reconnecting through failures
- waits for Bluetooth to come back while reconnecting
- shares the reconnection with a connect call
- keeps the priority the app chose through a reconnection, and starts a new connection without it — Android only
- connects again when the link dropped just as it connected
- keeps the reason of a drop that arrived just as the device connected
- gives a connect call its own timeout while reconnecting, and keeps reconnecting
- publishes the drop and the reconnection
- pauses longer each time a device drops right after connecting
- reports a removed bond as pairing required — iOS only
- tells a removed bond from other failures — Android only
- keeps a connection the app didn't end for the next start
- stops keeping a connection that ended without the app
- continues the connections the app didn't end when it starts again
- doesn't continue a connection the app ended before it was restored
- ends a link iOS restored that the app didn't keep connected — iOS only
- keeps a link iOS restored when the app connects to it before Bluetooth is on — iOS only
- disconnects a link iOS restored even before the restore ran — iOS only
- applies the options of a connect call to a connection that's already up
- applies a connect call's options when another call connects the device first — iOS only
- continues a connection after a restart with the priority the app chose — Android only
- continues a connection after a restart with its own Android workarounds — Android only
- continues a connection after a restart with the Android workarounds set for every connection — Android only
- applies Android workarounds set after a restart to a continued connection's next reconnection — Android only
- builds Android workarounds set after a restart on the built-in ones, not on those set before it — Android only
- turns background connections on only when the app declares them — iOS only
- publishes connection attempts, retries, connections and disconnections
- maps platform disconnect errors to reasons
- remembers a device after it connects
- remembers nothing when asked not to
- reports remembered devices before they connect again
- lists every known connection, remembered devices included
- forgets a device and disconnects it
- keeps the identity the device was found by
- reads every characteristic's properties
- plans the setup steps from the workarounds and the bond — Android only
- applies a connection's own workarounds over the ones set for every connection — Android only
- ends the setup on the priority the app chose for the connection — Android only
- retries nothing when retrying transient errors is switched off — Android only

## background

- keeps the app running while a device is connected or reconnecting — Android only
- keeps the app running through a drop that's followed by reconnecting — Android only
- stops keeping the app running once no device is connected — Android only
- starts the service again when the app returns after Android refused it — Android only
- starts the service again when the app returns after Android stopped it — Android only
- doesn't keep the app running when its manifest doesn't ask for it — Android only
- names the notification from the app's manifest, or after the app — Android only
- counts an app launched in the background as in the background — iOS only
- keeps what the system said last when the state at launch arrives late — iOS only

## gatt

- reads a characteristic's value
- writes a value with and without response
- refuses an operation on a characteristic the device doesn't have
- refuses an operation the characteristic doesn't allow
- refuses a value longer than the write allows
- gives up on an operation after its timeout
- stops at once when the app cancels an operation, without calling it a timeout
- names the error the device answered with
- asks for pairing when the characteristic needs it
- publishes each operation for diagnostics
- names Android's own statuses apart from the device's errors — Android only
- reports a disconnect during an operation as not connected — Android only
- names the requests Android refuses to send — Android only
- subscribes and delivers each notification
- refuses a second subscription to the same characteristic
- refuses to subscribe to a characteristic that neither notifies nor indicates
- uses notifications when it can and indications otherwise
- switches notifications back on after a reconnect
- doesn't report a disconnect while switching notifications back on
- doesn't switch notifications back on for a subscription removed meanwhile
- reports when notifications can't be switched back on
- stops notifications when the subscription is removed
- removes a forgotten device's subscriptions
- keeps a subscription the app didn't remove for the next start
- delivers every value received before the app subscribed again, in order, then the new ones
- keeps a detached subscription's notifications on and hands its values to the next subscribe, in order
- switches a restored subscription back on when its device connects
- says how many values it dropped when more arrived than it keeps
- tells the app when notifications couldn't be switched back on before it subscribed again
- drops a forgotten device's saved subscriptions
- forgets a device's saved subscriptions even while they are still loading, and keeps the other devices'
- forgets a device's saved subscriptions when the forget comes before they start loading
- reports the most one write carries
- cuts data to the maximum write length and sends the chunks in order
- never writes more than 512 bytes at once, even when the connection allows more
- stops at the chunk that failed and says which one and how many bytes were sent before it
- sends nothing for empty data
- refuses a chunked write the characteristic doesn't allow, before sending anything
- reads the signal strength
- gives up reading the signal strength after its timeout
- reads a descriptor's value
- writes a descriptor's value
- refuses a descriptor the characteristic doesn't have, naming the ones it has
- refuses to write the notification descriptor, pointing to subscribe
- names the descriptor the device refused
- gives up on a descriptor operation after its timeout

## bonding

- pairs by reading the trigger
- reports a declined pairing as pairing required
- refuses a trigger the device doesn't have
- refuses a trigger that can't be read
- bonds explicitly, then reads the trigger to confirm — Android only
- skips bonding when already bonded — Android only
- reports the bond state now, then each change — Android only
- removes the bond — Android only

## diagnostics

- records nothing while diagnostics are off
- records each published event with its time and the app's state
- keeps only the newest events up to the capacity
- returns the events at or after a given time
- saves the recorded events so they survive the app being killed
- restores the events saved before a relaunch
- deletes the stored events when cleared or turned off
- delivers every event recorded after a listener is added
- records GATT operations only when asked to

## architecture

- the rules see the production sources
- no layer imports more than it may
- no feature uses another feature's code
- no file outside the Nitro module touches Nitro or React Native — Android only
