import { SafeAreaProvider, SafeAreaView } from 'react-native-safe-area-context'
import App from './App'

// Keeps the guide's app clear of the notch and the status bar, which the guide leaves out.
export function Root() {
  return (
    <SafeAreaProvider>
      <SafeAreaView style={{ flex: 1 }}>
        <App />
      </SafeAreaView>
    </SafeAreaProvider>
  )
}
