import '../models/provider_data_models.dart';
import '../services/api_service.dart';

/// Repository communicating with Spring Boot real-world provider endpoints.
/// Preserves honest 503 unavailable payloads — never fabricates readings.
class ProviderRepository {
  final ApiService _apiService;

  ProviderRepository(this._apiService);

  Future<GridObservationModel> fetchCurrentGrid({
    String region = 'IN_NATIONAL_GRID_PROXY',
    double? lat,
    double? lng,
  }) async {
    try {
      final resp = await _apiService.get('/api/grid/current', queryParameters: {
        'region': region,
        if (lat != null) 'lat': lat,
        if (lng != null) 'lng': lng,
      });
      return GridObservationModel.fromJson(
          Map<String, dynamic>.from(resp.data as Map));
    } on ApiException catch (e) {
      if (e.statusCode == 503 && e.data is Map) {
        return GridObservationModel.fromJson(
            Map<String, dynamic>.from(e.data as Map));
      }
      rethrow;
    }
  }

  Future<WeatherObservationModel> fetchCurrentWeather({
    String region = 'IN_NATIONAL_GRID_PROXY',
    double? lat,
    double? lng,
  }) async {
    try {
      final resp =
          await _apiService.get('/api/weather/current', queryParameters: {
        'region': region,
        if (lat != null) 'lat': lat,
        if (lng != null) 'lng': lng,
      });
      return WeatherObservationModel.fromJson(
          Map<String, dynamic>.from(resp.data as Map));
    } on ApiException catch (e) {
      if (e.statusCode == 503 && e.data is Map) {
        return WeatherObservationModel.fromJson(
            Map<String, dynamic>.from(e.data as Map));
      }
      rethrow;
    }
  }

  Future<RenewableSnapshotModel> fetchCurrentRenewable({
    String region = 'IN_NATIONAL_GRID_PROXY',
    double? lat,
    double? lng,
  }) async {
    try {
      final resp =
          await _apiService.get('/api/renewable/current', queryParameters: {
        'region': region,
        if (lat != null) 'lat': lat,
        if (lng != null) 'lng': lng,
      });
      return RenewableSnapshotModel.fromJson(
          Map<String, dynamic>.from(resp.data as Map));
    } on ApiException catch (e) {
      if (e.statusCode == 503 && e.data is Map) {
        return RenewableSnapshotModel.fromJson(
            Map<String, dynamic>.from(e.data as Map));
      }
      rethrow;
    }
  }

  Future<List<ProviderStatusModel>> fetchProviderStatuses() async {
    final resp = await _apiService.get('/api/providers/status');
    if (resp.data is List) {
      return (resp.data as List)
          .whereType<Map>()
          .map((e) =>
              ProviderStatusModel.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }

  Future<ProviderStatusModel> updateProviderConfig(
    String providerKey,
    Map<String, dynamic> payload,
  ) async {
    final resp = await _apiService.put(
      '/api/admin/providers/$providerKey',
      data: payload,
    );
    return ProviderStatusModel.fromJson(
        Map<String, dynamic>.from(resp.data as Map));
  }

  Future<void> triggerProviderSync(String providerKey, {String? region}) async {
    final suffix = (region != null && region.isNotEmpty)
        ? '?region=${Uri.encodeQueryComponent(region)}'
        : '';
    await _apiService.post('/api/admin/providers/$providerKey/sync$suffix');
  }
}
