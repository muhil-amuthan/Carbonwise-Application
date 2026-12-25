import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:provider/provider.dart';
import 'package:carbonwise/models/electricity_consumption_model.dart';
import 'package:carbonwise/models/emission_summary_model.dart';
import 'package:carbonwise/models/household_model.dart';
import 'package:carbonwise/providers/auth_provider.dart';
import 'package:carbonwise/providers/household_provider.dart';
import 'package:carbonwise/repositories/auth_repository.dart';
import 'package:carbonwise/repositories/household_repository.dart';
import 'package:carbonwise/screens/households/households_screen.dart';
import 'package:carbonwise/services/api_service.dart';
import 'package:carbonwise/services/auth_service.dart';

class _FakeHouseholdRepository extends HouseholdRepository {
  List<Household> store;
  bool shouldFail = false;

  _FakeHouseholdRepository({List<Household>? initial})
      : store = initial ?? [],
        super(ApiService(customBaseUrl: 'https://example.invalid'));

  @override
  Future<List<Household>> fetchHouseholds() async {
    if (shouldFail) throw ApiException(statusCode: 503, message: 'Unavailable');
    return List.of(store);
  }

  @override
  Future<Household> getHousehold(String id) async {
    return store.firstWhere((h) => h.id == id);
  }

  @override
  Future<Household> createHousehold(Map<String, dynamic> payload) async {
    final created = Household(
      id: 'h-${store.length + 1}',
      name: payload['name'] as String,
      country: payload['country']?.toString(),
      latitude: (payload['latitude'] as num?)?.toDouble(),
      longitude: (payload['longitude'] as num?)?.toDouble(),
      gridRegion: Household.previewGridRegion(
        latitude: (payload['latitude'] as num?)?.toDouble(),
        longitude: (payload['longitude'] as num?)?.toDouble(),
        country: payload['country']?.toString(),
      ),
      gridRegionSupported: Household.previewGridRegion(
            latitude: (payload['latitude'] as num?)?.toDouble(),
            longitude: (payload['longitude'] as num?)?.toDouble(),
            country: payload['country']?.toString(),
          ) ==
          Household.regionIndiaProxy,
      isPrimary: payload['isPrimary'] == true,
    );
    store.add(created);
    return created;
  }

  @override
  Future<void> deleteHousehold(String id) async {
    store.removeWhere((h) => h.id == id);
  }

  @override
  Future<List<ElectricityConsumption>> fetchReadings(
    String householdId, {
    String? entryType,
  }) async {
    return const [];
  }

  @override
  Future<HouseholdEmissionsSummary> fetchEmissionsSummary(
    String householdId,
  ) async {
    return const HouseholdEmissionsSummary(
      householdId: 'h-1',
      householdName: 'Test Home',
      gridRegion: 'IN_NATIONAL_GRID_PROXY',
      gridRegionSupported: true,
      totalConsumptionKwh: 0,
      calculatedConsumptionKwh: 0,
      totalEmissionKgCo2e: 0,
      measuredEmissionKgCo2e: 0,
      estimatedEmissionKgCo2e: 0,
      predictedEmissionKgCo2e: 0,
      entryCount: 0,
      unavailableCount: 0,
      formula: CalculationEntry.defaultFormula,
      isLive: false,
      entries: [],
    );
  }
}

void main() {
  group('Household & Carbon models', () {
    test('Household.previewGridRegion resolves India proxy vs unsupported', () {
      expect(
        Household.previewGridRegion(latitude: 13.0827, longitude: 80.2707),
        Household.regionIndiaProxy,
      );
      expect(
        Household.previewGridRegion(country: 'India'),
        Household.regionIndiaProxy,
      );
      expect(
        Household.previewGridRegion(latitude: 51.5074, longitude: -0.1278),
        Household.regionUnsupported,
      );
    });

    test('Household.fromJson parses full DTO and rejects missing id/name', () {
      final h = Household.fromJson({
        'id': 'h-1',
        'userId': 'u-1',
        'name': 'Chennai Home',
        'city': 'Chennai',
        'state': 'Tamil Nadu',
        'country': 'India',
        'latitude': 13.0827,
        'longitude': 80.2707,
        'gridRegion': 'IN_NATIONAL_GRID_PROXY',
        'gridRegionSupported': true,
        'isPrimary': true,
        'occupants': 4,
      });
      expect(h.displayLocation, 'Chennai, Tamil Nadu, India');
      expect(h.hasCoordinates, isTrue);
      expect(h.isPrimary, isTrue);

      expect(() => Household.fromJson({'name': 'No ID'}), throwsFormatException);
      expect(() => Household.fromJson({'id': 'h-2'}), throwsFormatException);
    });

    test('CalculationEntry.fromJson preserves UNAVAILABLE nulls honestly', () {
      final entry = CalculationEntry.fromJson({
        'consumptionKwh': 100.0,
        'carbonIntensityGco2ePerKwh': null,
        'emissionKgCo2e': null,
        'classification': 'UNAVAILABLE',
        'gridRegion': 'UNSUPPORTED',
        'intensitySource': 'NONE',
        'isLive': false,
        'limitation': 'No supported provider',
      });
      expect(entry.isUnavailable, isTrue);
      expect(entry.carbonIntensityGco2ePerKwh, isNull);
      expect(entry.emissionKgCo2e, isNull);
      expect(entry.isLive, isFalse);
    });

    test('ElectricityConsumption.fromJson parses nested predicted emission',
        () {
      final reading = ElectricityConsumption.fromJson({
        'id': 'e-1',
        'householdId': 'h-1',
        'entryType': 'MONTHLY',
        'consumptionKwh': 250.5,
        'previousMeterReading': 1000.0,
        'meterReading': 1250.5,
        'periodStart': '2026-11-01T00:00:00',
        'periodEnd': '2026-11-30T23:59:00',
        'readingSource': 'MANUAL',
        'emission': {
          'consumptionKwh': 250.5,
          'carbonIntensityGco2ePerKwh': 700.0,
          'emissionKgCo2e': 175.35,
          'classification': 'PREDICTED',
          'gridRegion': 'IN_NATIONAL_GRID_PROXY',
          'intensitySource': 'AI_RF_FORECAST_PROXY',
          'isLive': false,
        },
      });
      expect(reading.emission?.classification, 'PREDICTED');
      expect(reading.emission?.emissionKgCo2e, 175.35);
      expect(reading.emission?.isLive, isFalse);
    });
  });

  group('HouseholdProvider state transitions', () {
    test('loads, creates, deletes households and surfaces errors honestly',
        () async {
      final repo = _FakeHouseholdRepository();
      final provider = HouseholdProvider(repo);

      await provider.loadHouseholds();
      expect(provider.households, isEmpty);
      expect(provider.error, isNull);

      final created = await provider.createHousehold({
        'name': 'Main Home',
        'latitude': 13.0827,
        'longitude': 80.2707,
        'isPrimary': true,
      });
      expect(created, isNotNull);
      expect(provider.households.length, 1);
      expect(provider.households.first.gridRegion, Household.regionIndiaProxy);

      final deleted = await provider.deleteHousehold(created!.id);
      expect(deleted, isTrue);
      expect(provider.households, isEmpty);

      repo.shouldFail = true;
      await provider.loadHouseholds();
      expect(provider.error, contains('Unavailable'));
    });
  });

  testWidgets('HouseholdsScreen renders loaded households honestly',
      (tester) async {
    final fakeHouseholdRepo = _FakeHouseholdRepository(initial: [
      const Household(
        id: 'h-1',
        name: 'Chennai Apartment',
        city: 'Chennai',
        country: 'India',
        gridRegion: 'IN_NATIONAL_GRID_PROXY',
        gridRegionSupported: true,
        isPrimary: true,
      ),
    ]);
    final authService =
        AuthService(ApiService(customBaseUrl: 'https://example.invalid'));
    final authProvider = AuthProvider(AuthRepository(authService));
    final householdProvider = HouseholdProvider(fakeHouseholdRepo);

    await tester.pumpWidget(
      MultiProvider(
        providers: [
          ChangeNotifierProvider<AuthProvider>.value(value: authProvider),
          ChangeNotifierProvider<HouseholdProvider>.value(
              value: householdProvider),
        ],
        child: const MaterialApp(home: HouseholdsScreen()),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Chennai Apartment'), findsOneWidget);
    expect(find.text('PRIMARY'), findsOneWidget);
    expect(find.text('IN_NATIONAL_GRID_PROXY'), findsOneWidget);
  });
}
