import 'react-native-nitro-modules'
import { Connection } from './specs/Connection.nitro'

export {
  ble,
  BleError,
  Device,
  type AndroidConnectionOptions,
  type AndroidDevice,
  type BackgroundTask,
  type BondState,
  type Characteristic,
  type CreateBondOptions,
  type GetServicesOptions,
  type CharacteristicProperty,
  type ConnectionChange,
  type ConnectionState,
  type ConnectOptions,
  type ConnectTarget,
  type DeviceIdentity,
  type DisconnectReason,
  type LastDisconnect,
  type Service,
  type ServiceCacheRefresh,
  type BleConfig,
  type BleErrorCode,
  type BleErrorDetails,
  type OperationOptions,
  type SubscribeOptions,
  type WriteOptions,
  type ManufacturerData,
  type Scan,
  type ScanNameFilter,
  type ScannedDevice,
  type ScanOptions,
  type ScanStop,
  type ScanStopReason,
  type BluetoothAdapterState,
  type BluetoothPermission,
  type DiagnosticAppState,
  type DiagnosticEvent,
  type DiagnosticEventType,
  type DiagnosticsConfig,
  type Subscription,
} from './api/ble'

// Restoring starts as soon as the app loads Bonded, before any screen asks, so a background relaunch continues the
// connections too (decision R4).
Connection.start()
