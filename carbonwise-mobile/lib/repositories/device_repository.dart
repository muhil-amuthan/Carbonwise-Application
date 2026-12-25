import 'package:shared_preferences/shared_preferences.dart';
import '../core/constants/app_constants.dart';
import '../services/api_service.dart';
import '../models/device_model.dart';

class DeviceRepository {
  final ApiService _apiService;

  DeviceRepository(this._apiService);

  Future<String?> _getUserId([String? explicitUserId]) async {
    if (explicitUserId != null && explicitUserId.isNotEmpty) return explicitUserId;
    final prefs = await SharedPreferences.getInstance();
    return prefs.getString(AppConstants.userIdKey);
  }

  Future<List<Device>> fetchDevices({String? userId}) async {
    final uid = await _getUserId(userId);
    final queryParams = (uid != null && uid.isNotEmpty) ? {'userId': uid} : null;
    final response = await _apiService.get('/api/device', queryParameters: queryParams);
    if (response.data is List) {
      return (response.data as List)
          .whereType<Map>()
          .map((e) => Device.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }

  Future<Device> addDevice(Map<String, dynamic> deviceData, {String? userId}) async {
    final uid = await _getUserId(userId);
    final path = (uid != null && uid.isNotEmpty)
        ? '/api/device?userId=${Uri.encodeQueryComponent(uid)}'
        : '/api/device';
    final response = await _apiService.post(path, data: deviceData);
    return Device.fromJson(Map<String, dynamic>.from(response.data as Map));
  }

  Future<Device> updateDevice(String id, Map<String, dynamic> deviceData) async {
    final response = await _apiService.put('/api/device/$id', data: deviceData);
    return Device.fromJson(Map<String, dynamic>.from(response.data as Map));
  }

  Future<void> deleteDevice(String id) async {
    await _apiService.delete('/api/device/$id');
  }
}
