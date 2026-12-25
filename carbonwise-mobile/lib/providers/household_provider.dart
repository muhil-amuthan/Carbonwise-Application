import 'package:flutter/material.dart';
import '../models/electricity_consumption_model.dart';
import '../models/emission_summary_model.dart';
import '../models/household_model.dart';
import '../repositories/household_repository.dart';

class HouseholdProvider extends ChangeNotifier {
  final HouseholdRepository _repository;

  List<Household> _households = [];
  Household? _selectedHousehold;
  List<ElectricityConsumption> _readings = [];
  HouseholdEmissionsSummary? _emissionsSummary;
  List<GridRegionInfo> _regions = [];

  bool _isLoading = false;
  bool _isDetailLoading = false;
  bool _isSubmitting = false;
  String? _error;

  HouseholdProvider(this._repository);

  List<Household> get households => _households;
  Household? get selectedHousehold => _selectedHousehold;
  List<ElectricityConsumption> get readings => _readings;
  HouseholdEmissionsSummary? get emissionsSummary => _emissionsSummary;
  List<GridRegionInfo> get regions => _regions;
  bool get isLoading => _isLoading;
  bool get isDetailLoading => _isDetailLoading;
  bool get isSubmitting => _isSubmitting;
  String? get error => _error;

  void clearError() {
    _error = null;
    notifyListeners();
  }

  Future<void> loadHouseholds() async {
    _isLoading = true;
    _error = null;
    notifyListeners();

    try {
      _households = await _repository.fetchHouseholds();
      _error = null;
    } catch (e) {
      _error = e.toString();
    } finally {
      _isLoading = false;
      notifyListeners();
    }
  }

  Future<void> loadRegions() async {
    try {
      _regions = await _repository.fetchRegions();
      notifyListeners();
    } catch (_) {
      // Non-fatal metadata fetch; do not fabricate regions.
    }
  }

  Future<void> loadHouseholdDetail(String householdId,
      {String? entryType}) async {
    _isDetailLoading = true;
    _error = null;
    notifyListeners();

    try {
      final results = await Future.wait([
        _repository.getHousehold(householdId),
        _repository.fetchReadings(householdId, entryType: entryType),
        _repository.fetchEmissionsSummary(householdId),
      ]);
      _selectedHousehold = results[0] as Household;
      _readings = results[1] as List<ElectricityConsumption>;
      _emissionsSummary = results[2] as HouseholdEmissionsSummary;
      _error = null;
    } catch (e) {
      _error = e.toString();
    } finally {
      _isDetailLoading = false;
      notifyListeners();
    }
  }

  Future<Household?> createHousehold(Map<String, dynamic> payload) async {
    _isSubmitting = true;
    _error = null;
    notifyListeners();

    try {
      final created = await _repository.createHousehold(payload);
      await loadHouseholds();
      return created;
    } catch (e) {
      _error = e.toString();
      notifyListeners();
      return null;
    } finally {
      _isSubmitting = false;
      notifyListeners();
    }
  }

  Future<Household?> updateHousehold(
    String id,
    Map<String, dynamic> payload,
  ) async {
    _isSubmitting = true;
    _error = null;
    notifyListeners();

    try {
      final updated = await _repository.updateHousehold(id, payload);
      _selectedHousehold = updated;
      await loadHouseholds();
      return updated;
    } catch (e) {
      _error = e.toString();
      notifyListeners();
      return null;
    } finally {
      _isSubmitting = false;
      notifyListeners();
    }
  }

  Future<bool> deleteHousehold(String id) async {
    _isSubmitting = true;
    _error = null;
    notifyListeners();

    try {
      await _repository.deleteHousehold(id);
      _households = _households.where((h) => h.id != id).toList();
      if (_selectedHousehold?.id == id) {
        _selectedHousehold = null;
        _readings = [];
        _emissionsSummary = null;
      }
      return true;
    } catch (e) {
      _error = e.toString();
      return false;
    } finally {
      _isSubmitting = false;
      notifyListeners();
    }
  }

  Future<ElectricityConsumption?> addReading(
    String householdId,
    Map<String, dynamic> payload,
  ) async {
    _isSubmitting = true;
    _error = null;
    notifyListeners();

    try {
      final created = await _repository.addReading(householdId, payload);
      await loadHouseholdDetail(householdId);
      return created;
    } catch (e) {
      _error = e.toString();
      notifyListeners();
      return null;
    } finally {
      _isSubmitting = false;
      notifyListeners();
    }
  }

  Future<bool> deleteReading(String householdId, String entryId) async {
    _isSubmitting = true;
    _error = null;
    notifyListeners();

    try {
      await _repository.deleteReading(householdId, entryId);
      await loadHouseholdDetail(householdId);
      return true;
    } catch (e) {
      _error = e.toString();
      return false;
    } finally {
      _isSubmitting = false;
      notifyListeners();
    }
  }
}
