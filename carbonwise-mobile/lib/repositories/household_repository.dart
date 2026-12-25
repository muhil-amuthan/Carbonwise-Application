import '../models/electricity_consumption_model.dart';
import '../models/emission_summary_model.dart';
import '../models/household_model.dart';
import '../services/api_service.dart';

/// Repository talking exclusively to the real Spring Boot backend.
/// Never returns fabricated households, readings, or emissions.
class HouseholdRepository {
  final ApiService _apiService;

  HouseholdRepository(this._apiService);

  Future<List<Household>> fetchHouseholds() async {
    final response = await _apiService.get('/api/households');
    if (response.data is List) {
      return (response.data as List)
          .whereType<Map>()
          .map((e) => Household.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }

  Future<Household> getHousehold(String id) async {
    final response = await _apiService.get('/api/households/$id');
    return Household.fromJson(Map<String, dynamic>.from(response.data as Map));
  }

  Future<Household> createHousehold(Map<String, dynamic> payload) async {
    final response = await _apiService.post('/api/households', data: payload);
    return Household.fromJson(Map<String, dynamic>.from(response.data as Map));
  }

  Future<Household> updateHousehold(
    String id,
    Map<String, dynamic> payload,
  ) async {
    final response =
        await _apiService.put('/api/households/$id', data: payload);
    return Household.fromJson(Map<String, dynamic>.from(response.data as Map));
  }

  Future<void> deleteHousehold(String id) async {
    await _apiService.delete('/api/households/$id');
  }

  Future<List<ElectricityConsumption>> fetchReadings(
    String householdId, {
    String? entryType,
  }) async {
    final query = (entryType != null && entryType.isNotEmpty)
        ? {'entryType': entryType}
        : null;
    final response = await _apiService.get(
      '/api/households/$householdId/electricity',
      queryParameters: query,
    );
    if (response.data is List) {
      return (response.data as List)
          .whereType<Map>()
          .map((e) => ElectricityConsumption.fromJson(
              Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }

  Future<ElectricityConsumption> addReading(
    String householdId,
    Map<String, dynamic> payload,
  ) async {
    final response = await _apiService.post(
      '/api/households/$householdId/electricity',
      data: payload,
    );
    return ElectricityConsumption.fromJson(
        Map<String, dynamic>.from(response.data as Map));
  }

  Future<void> deleteReading(String householdId, String entryId) async {
    await _apiService
        .delete('/api/households/$householdId/electricity/$entryId');
  }

  Future<HouseholdEmissionsSummary> fetchEmissionsSummary(
    String householdId,
  ) async {
    final response =
        await _apiService.get('/api/households/$householdId/emissions');
    return HouseholdEmissionsSummary.fromJson(
        Map<String, dynamic>.from(response.data as Map));
  }

  Future<List<GridRegionInfo>> fetchRegions() async {
    final response = await _apiService.get('/api/carbon/regions');
    if (response.data is List) {
      return (response.data as List)
          .whereType<Map>()
          .map((e) => GridRegionInfo.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }

  Future<CalculationEntry> calculateCarbon(Map<String, dynamic> payload) async {
    final response =
        await _apiService.post('/api/carbon/calculate', data: payload);
    return CalculationEntry.fromJson(
        Map<String, dynamic>.from(response.data as Map));
  }
}
