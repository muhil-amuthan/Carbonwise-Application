import 'package:flutter/material.dart';
import '../repositories/prediction_repository.dart';
import '../models/prediction_model.dart';

class PredictionProvider extends ChangeNotifier {
  final PredictionRepository _repository;
  Prediction? _prediction1h;
  Prediction? _prediction6h;
  Prediction? _prediction12h;
  Prediction? _prediction24h;
  bool _isLoading = false;
  String? _error;

  PredictionProvider(this._repository);

  Prediction? get prediction1h => _prediction1h;
  Prediction? get prediction6h => _prediction6h;
  Prediction? get prediction12h => _prediction12h;
  Prediction? get prediction24h => _prediction24h;
  bool get isLoading => _isLoading;
  String? get error => _error;

  Future<void> _loadSingle(
    Future<Prediction> Function() loader,
    void Function(Prediction?) setter,
  ) async {
    _isLoading = true;
    _error = null;
    notifyListeners();
    try {
      setter(await loader());
    } catch (e) {
      setter(null);
      _error = e.toString();
    } finally {
      _isLoading = false;
      notifyListeners();
    }
  }

  Future<void> fetchPrediction1h() =>
      _loadSingle(_repository.fetchPrediction1h, (p) => _prediction1h = p);

  Future<void> fetchPrediction6h() =>
      _loadSingle(_repository.fetchPrediction6h, (p) => _prediction6h = p);

  Future<void> fetchPrediction12h() =>
      _loadSingle(_repository.fetchPrediction12h, (p) => _prediction12h = p);

  Future<void> fetchPrediction24h() =>
      _loadSingle(_repository.fetchPrediction24h, (p) => _prediction24h = p);

  Future<void> fetchAllPredictions() async {
    _isLoading = true;
    _error = null;
    notifyListeners();

    final errors = <String>[];

    Future<void> run(
      String label,
      Future<Prediction> Function() loader,
      void Function(Prediction?) setter,
    ) async {
      try {
        setter(await loader());
      } catch (e) {
        setter(null);
        errors.add('$label: $e');
      }
    }

    await Future.wait([
      run('6h', _repository.fetchPrediction6h, (p) => _prediction6h = p),
      run('12h', _repository.fetchPrediction12h, (p) => _prediction12h = p),
      run('24h', _repository.fetchPrediction24h, (p) => _prediction24h = p),
    ]);

    _error = errors.isEmpty ? null : errors.join(' | ');
    _isLoading = false;
    notifyListeners();
  }
}
