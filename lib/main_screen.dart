import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter_blue_plus/flutter_blue_plus.dart';
import 'package:location/location.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:flutter_local_notifications/flutter_local_notifications.dart';
import 'package:background_fetch/background_fetch.dart';

class MainScreen extends StatefulWidget {
  const MainScreen({super.key});

  @override
  State<MainScreen> createState() => _MainScreenState();
}

class _MainScreenState extends State<MainScreen> {
  FlutterBluePlus flutterBlue = FlutterBluePlus.instance;
  Location location = Location();
  List<BluetoothDevice> devices = [];
  Map<String, BluetoothDevice> connectedDevices = {};
  Map<String, LocationData?> deviceLocations = {};
  String status = '初始化中...';
  FlutterLocalNotificationsPlugin flutterLocalNotificationsPlugin = FlutterLocalNotificationsPlugin();

  @override
  void initState() {
    super.initState();
    initializeNotifications();
    checkPermissions();
    setupBluetoothListeners();
    initBackgroundFetch();
  }

  void initBackgroundFetch() {
    BackgroundFetch.configure(
      BackgroundFetchConfig(
        minimumFetchInterval: 15, // 最小15分钟
        stopOnTerminate: false,
        startOnBoot: true,
        enableHeadless: true,
        requiresBatteryNotLow: false,
        requiresCharging: false,
        requiresStorageNotLow: false,
        requiresDeviceIdle: false,
        requiredNetworkType: NetworkType.NONE,
      ),
      (String taskId) async {
        // 后台任务执行
        print('[BackgroundFetch] 执行任务: $taskId');
        // 检查蓝牙状态
        bool isBluetoothOn = await flutterBlue.isOn;
        if (isBluetoothOn) {
          // 扫描设备
          flutterBlue.startScan(timeout: const Duration(seconds: 2));
        }
        // 完成任务
        BackgroundFetch.finish(taskId);
      },
    );
  }

  Future<void> initializeNotifications() async {
    const AndroidInitializationSettings initializationSettingsAndroid = AndroidInitializationSettings('app_icon');
    const InitializationSettings initializationSettings = InitializationSettings(
      android: initializationSettingsAndroid,
    );
    await flutterLocalNotificationsPlugin.initialize(initializationSettings);
  }

  Future<void> checkPermissions() async {
    // 检查蓝牙权限
    bool isBluetoothOn = await flutterBlue.isOn;
    if (!isBluetoothOn) {
      setState(() {
        status = '请开启蓝牙';
      });
      return;
    }

    // 检查位置权限
    bool serviceEnabled;
    PermissionStatus permissionGranted;

    serviceEnabled = await location.serviceEnabled();
    if (!serviceEnabled) {
      serviceEnabled = await location.requestService();
      if (!serviceEnabled) {
        setState(() {
          status = '请开启位置服务';
        });
        return;
      }
    }

    permissionGranted = await location.hasPermission();
    if (permissionGranted == PermissionStatus.denied) {
      permissionGranted = await location.requestPermission();
      if (permissionGranted != PermissionStatus.granted) {
        setState(() {
          status = '请授予位置权限';
        });
        return;
      }
    }

    setState(() {
      status = '就绪';
    });
  }

  void setupBluetoothListeners() {
    // 监听蓝牙状态变化
    flutterBlue.state.listen((state) {
      if (state == BluetoothState.on) {
        setState(() {
          status = '蓝牙已开启';
        });
        scanForDevices();
      } else {
        setState(() {
          status = '蓝牙已关闭';
        });
      }
    });

    // 监听设备连接状态
    flutterBlue.connectedDevices.listen((devices) {
      for (var device in devices) {
        connectedDevices[device.id.id] = device;
      }
      setState(() {});
    });

    // 监听连接状态变化
    flutterBlue.connectionState.listen((connectionState) {
      for (var entry in connectionState.entries) {
        var device = entry.key;
        var state = entry.value;
        
        if (state == BluetoothConnectionState.connected) {
          connectedDevices[device.id.id] = device;
          recordLocation(device, 'connected');
          showNotification('蓝牙设备已连接', '${device.name ?? '未知设备'} 已连接');
        } else if (state == BluetoothConnectionState.disconnected) {
          connectedDevices.remove(device.id.id);
          recordLocation(device, 'disconnected');
          showNotification('蓝牙设备已断开', '${device.name ?? '未知设备'} 已断开，已记录位置');
        }
        setState(() {});
      }
    });
  }

  void scanForDevices() {
    flutterBlue.startScan(timeout: const Duration(seconds: 4));
    flutterBlue.scanResults.listen((results) {
      for (var result in results) {
        if (!devices.any((d) => d.id == result.device.id)) {
          setState(() {
            devices.add(result.device);
          });
        }
      }
    });
  }

  Future<void> recordLocation(BluetoothDevice device, String eventType) async {
    try {
      LocationData currentLocation = await location.getLocation();
      deviceLocations[device.id.id] = currentLocation;
      
      // 保存最后一次断开连接的位置
      if (eventType == 'disconnected') {
        SharedPreferences prefs = await SharedPreferences.getInstance();
        await prefs.setDouble('${device.id.id}_latitude', currentLocation.latitude!);
        await prefs.setDouble('${device.id.id}_longitude', currentLocation.longitude!);
        await prefs.setString('${device.id.id}_timestamp', DateTime.now().toIso8601String());
        await prefs.setString('${device.id.id}_name', device.name ?? '未知设备');
      }
    } catch (e) {
      print('获取位置失败: $e');
    }
  }

  Future<void> showNotification(String title, String body) async {
    const AndroidNotificationDetails androidPlatformChannelSpecifics = AndroidNotificationDetails(
      'bluetooth_tracker_channel',
      '蓝牙设备追踪',
      importance: Importance.max,
      priority: Priority.high,
    );
    const NotificationDetails platformChannelSpecifics = NotificationDetails(
      android: androidPlatformChannelSpecifics,
    );
    await flutterLocalNotificationsPlugin.show(
      0,
      title,
      body,
      platformChannelSpecifics,
    );
  }

  Future<void> getLastKnownLocation(String deviceId, String deviceName) async {
    SharedPreferences prefs = await SharedPreferences.getInstance();
    double? latitude = prefs.getDouble('${deviceId}_latitude');
    double? longitude = prefs.getDouble('${deviceId}_longitude');
    String? timestamp = prefs.getString('${deviceId}_timestamp');

    if (latitude != null && longitude != null) {
      showDialog(
        context: context,
        builder: (context) => AlertDialog(
          title: Text('$deviceName 最后位置'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text('经纬度: $latitude, $longitude'),
              if (timestamp != null) Text('时间: ${DateTime.parse(timestamp)}'),
              const SizedBox(height: 16),
              Text('请在附近寻找设备'),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('确定'),
            ),
          ],
        ),
      );
    } else {
      showDialog(
        context: context,
        builder: (context) => AlertDialog(
          title: Text('$deviceName'),
          content: const Text('没有找到最后位置记录'),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context),
              child: const Text('确定'),
            ),
          ],
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('蓝牙设备追踪'),
      ),
      body: Padding(
        padding: const EdgeInsets.all(16.0),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              '状态: $status',
              style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold),
            ),
            const SizedBox(height: 20),
            const Text(
              '已连接设备:',
              style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold),
            ),
            Expanded(
              child: ListView.builder(
                itemCount: connectedDevices.length,
                itemBuilder: (context, index) {
                  var device = connectedDevices.values.elementAt(index);
                  return Card(
                    child: ListTile(
                      title: Text(device.name ?? '未知设备'),
                      subtitle: Text('已连接'),
                      trailing: ElevatedButton(
                        onPressed: () => getLastKnownLocation(device.id.id, device.name ?? '未知设备'),
                        child: const Text('查看最后位置'),
                      ),
                    ),
                  );
                },
              ),
            ),
            const SizedBox(height: 20),
            const Text(
              '附近设备:',
              style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold),
            ),
            Expanded(
              child: ListView.builder(
                itemCount: devices.length,
                itemBuilder: (context, index) {
                  var device = devices[index];
                  bool isConnected = connectedDevices.containsKey(device.id.id);
                  return Card(
                    child: ListTile(
                      title: Text(device.name ?? '未知设备'),
                      subtitle: Text(isConnected ? '已连接' : '未连接'),
                      trailing: ElevatedButton(
                        onPressed: () => getLastKnownLocation(device.id.id, device.name ?? '未知设备'),
                        child: const Text('查看最后位置'),
                      ),
                    ),
                  );
                },
              ),
            ),
          ],
        ),
      ),
      floatingActionButton: FloatingActionButton(
        onPressed: scanForDevices,
        child: const Icon(Icons.refresh),
        tooltip: '刷新设备列表',
      ),
    );
  }
}
