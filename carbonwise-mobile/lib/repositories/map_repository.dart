import '../services/api_service.dart';

class MapRepository {
  final ApiService _apiService;

  MapRepository(this._apiService);

  Future<List<Map<String, dynamic>>> fetchCarbonHeatmap() async {
    final response = await _apiService.get('/api/gis/heatmap/carbon');
    if (response.data is List) {
      return (response.data as List)
          .whereType<Map>()
          .map((e) => Map<String, dynamic>.from(e))
          .toList();
    }
    return const [];
  }

  Future<List<Map<String, dynamic>>> fetchSensorLocations() async {
    final response = await _apiService.get('/api/gis/sensors');
    if (response.data is List) {
      return (response.data as List)
          .whereType<Map>()
          .map((e) => Map<String, dynamic>.from(e))
          .toList();
    }
    return const [];
  }

  Future<List<Map<String, dynamic>>> fetchHighRiskZones() async {
    final response = await _apiService.get('/api/gis/risk-zones');
    if (response.data is List) {
      return (response.data as List)
          .whereType<Map>()
          .map((e) => Map<String, dynamic>.from(e))
          .toList();
    }
    return const [];
  }
}
