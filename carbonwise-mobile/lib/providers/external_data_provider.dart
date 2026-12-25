import 'package:flutter/material.dart';
import '../models/provider_data_models.dart';
import '../repositories/provider_repository.dart';
import '../services/api_service.dart';

class ExternalDataProvider extends ChangeNotifier {
  final ProviderRepository _repository;

  GridObservationModel? _grid;
  WeatherObservationModel? _weather;
  RenewableSnapshotModel? _renewable;
  List<ProviderStatusModel> _statuses = [];
  bool _isLoading = false;
  bool _isMutating = false;
  bool _isOffline = false;
  String? _error;

  ExternalDataProvider(this._repository);

  GridObservationModel? get grid => _grid;
  WeatherObservationModel? get weather => _weather;
  RenewableSnapshotModel? get renewable => _renewable;
  List<ProviderStatusModel> get statuses => _statuses;
  bool get isLoading => _isLoading;
  bool get isMutating => _isMutating;
  bool get isOffline => _isOffline;
  String? get error => _error;

  Future<void> loadAll({
    String region = 'IN_NATIONAL_GRID_PROXY',
    double? lat,
    double? lng,
  }) async {
    _isLoading = true;
    _error = null;
    _isOffline = false;
    notifyListeners();

    try {
      final results = await Future.wait([
        _repository.fetchCurrentGrid(region: region, lat: lat, lng: lng),
        _repository.fetchCurrentWeather(region: region, lat: lat, lng: lng),
        _repository.fetchCurrentRenewable(region: region, lat: lat, lng: lng),
        _repository.fetchProviderStatuses(),
      ]);
      _grid = results[0] as GridObservationModel;
      _weather = results[1] as WeatherObservationModel;
      _renewable = results[2] as RenewableSnapshotModel;
      _statuses = results[3] as List<ProviderStatusModel>;
      _error = null;
    } on ApiException catch (e) {
      _isOffline = e.isNetworkError || e.isTimeout;
      _error = e.message;
    } catch (e) {
      _error = e.toString();
    } finally {
      _isLoading = false;
      notifyListeners();
    }
  }

  Future<void> loadStatusesOnly() async {
    _isLoading = true;
    _error = null;
    _isOffline = false;
    notifyListeners();
    try {
      _statuses = await _repository.fetchProviderStatuses();
    } on ApiException catch (e) {
      _isOffline = e.isNetworkError || e.isTimeout;
      _error = e.message;
    } catch (e) {
      _error = e.toString();
    } finally {
      _isLoading = false;
      notifyListeners();
    }
  }

  Future<bool> toggleProvider(String key, bool enabled) async {
    _isMutating = true;
    _error = null;
    notifyListeners();
    try {
      await _repository.updateProviderConfig(key, {'enabled': enabled});
      _statuses = await _repository.fetchProviderStatuses();
      return true;
    } catch (e) {
      _error = e.toString();
      return false;
    } finally {
      _isMutating = false;
      notifyListeners();
    }
  }

  Future<bool> setPreferred(String key) async {
    _isMutating = true;
    _error = null;
    notifyListeners();
    try {
      await _repository.updateProviderConfig(key, {'preferred': true});
      _statuses = await _repository.fetchProviderStatuses();
      return true;
    } catch (e) {
      _error = e.toString();
      return false;
    } finally {
      _isMutating = false;
      notifyListeners();
    }
  }

  Future<bool> syncProvider(String key, {String? region}) async {
    _isMutating = true;
    _error = null;
    notifyListeners();
    try {
      await _repository.triggerProviderSync(key, region: region);
      await loadAll(region: region ?? 'IN_NATIONAL_GRID_PROXY');
      return true;
    } catch (e) {
      _error = e.toString();
      return false;
    } finally {
      _isMutating = false;
      notifyListeners();
    }
  }
}
