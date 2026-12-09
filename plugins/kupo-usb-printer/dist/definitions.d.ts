export interface UsbDevice {
    name: string;
    vendorId: number;
    productId: number;
    productName: string;
    manufacturerName: string;
    hasBulkOut: boolean;
    isPrinterClass: boolean;
}
export interface KupoUsbPrinterPlugin {
    listDevices(): Promise<{
        devices: UsbDevice[];
    }>;
    requestPermission(options: {
        vendorId?: number;
        productId?: number;
    }): Promise<UsbDevice & {
        granted: boolean;
    }>;
    connect(options: {
        vendorId?: number;
        productId?: number;
    }): Promise<UsbDevice>;
    isConnected(): Promise<{
        connected: boolean;
        name?: string;
        vendorId?: number;
        productId?: number;
    }>;
    write(options: {
        data: string;
    }): Promise<void>;
    disconnect(): Promise<void>;
}
declare const KupoUsbPrinter: KupoUsbPrinterPlugin;
export default KupoUsbPrinter;
