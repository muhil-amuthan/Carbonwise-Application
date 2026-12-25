import '../services/api_service.dart';
import '../models/carbon_intensity_model.dart';

class CarbonRepository {
  final ApiService _apiService;

  CarbonRepository(this._apiService);

  /// Returns null when the backend reports 503 (no live grid reading available).
  /// Never fabricates live readings.
  Future<CarbonIntensity?> fetchLiveIntensity() async {
    try {
      final response = await _apiService.get('/api/consumer/carbon/live');
      if (response.data is Map) {
        final map = Map<String, dynamic>.from(response.data as Map);
        if (map['status'] == 'unavailable' ||
            (map['isLive'] == false && map['intensity'] == null)) {
          return null;
        }
        return CarbonIntensity.fromJson(map);
      }
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 503 || e.statusCode == 404) {
        return null;
      }
      rethrow;
    }
  }

  Future<List<CarbonIntensity>> fetchCarbonHistory({int days = 30}) async {
    final response = await _apiService.get(
      '/api/consumer/carbon/history',
      queryParameters: {'days': days},
    );
    if (response.data is List) {
      return (response.data as List)
          .whereType<Map>()
          .map((e) => CarbonIntensity.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }
}
