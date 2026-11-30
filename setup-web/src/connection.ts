import { Adb, AdbDaemonTransport } from "@yume-chan/adb";
import AdbWebCredentialStore from "@yume-chan/adb-credential-web";
import { AdbDaemonWebUsbDevice, AdbDaemonWebUsbDeviceManager } from "@yume-chan/adb-daemon-webusb";
import { PackageManager } from "@yume-chan/android-bin";
import type { Shell } from "./phone";

export interface Connection {
  name: string;
  shell: Shell;
  installApk(file: File): Promise<void>;
  /** Resolves when the phone is unplugged or the connection drops. */
  disconnected: Promise<void>;
  close(): Promise<void>;
}

export class ConnectError extends Error {
  constructor(
    readonly kind: "unsupported" | "cancelled" | "busy" | "failed",
    message: string,
  ) {
    super(message);
  }
}

export function webUsbSupported(): boolean {
  return AdbDaemonWebUsbDeviceManager.BROWSER !== undefined && window.isSecureContext;
}

const credentialStore = new AdbWebCredentialStore("Dolce Noia setup");

/**
 * Asks Chrome to show its device picker, then performs the adb handshake.
 * `onWaitingForApproval` fires once the USB link is up, while the phone shows "Allow USB debugging?".
 */
export async function connectUsb(onWaitingForApproval: () => void): Promise<Connection> {
  const manager = AdbDaemonWebUsbDeviceManager.BROWSER;
  if (!manager) throw new ConnectError("unsupported", "This browser can't talk to USB devices.");

  let device: AdbDaemonWebUsbDevice | undefined;
  try {
    device = await manager.requestDevice();
  } catch (e) {
    throw new ConnectError("failed", String((e as Error)?.message ?? e));
  }
  if (!device) throw new ConnectError("cancelled", "No phone was chosen.");

  let usb;
  try {
    usb = await device.connect();
  } catch (e) {
    if (e instanceof AdbDaemonWebUsbDevice.DeviceBusyError) {
      throw new ConnectError("busy", "Another program is using the phone's debugging connection.");
    }
    throw new ConnectError("failed", String((e as Error)?.message ?? e));
  }

  onWaitingForApproval();
  const transport = await AdbDaemonTransport.authenticate({
    serial: device.serial,
    connection: usb,
    credentialStore,
  });
  const adb = new Adb(transport);

  return {
    name: device.name || device.serial,
    shell: (command) => adb.subprocess.noneProtocol.spawnWaitText(command),
    installApk: async (file) => {
      const pm = new PackageManager(adb);
      // The browser's ReadableStream is what Tango expects at runtime; the types differ only nominally.
      await pm.installStream(file.size, file.stream() as never);
    },
    disconnected: adb.disconnected,
    close: () => adb.close(),
  };
}
