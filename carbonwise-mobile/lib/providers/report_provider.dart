import 'package:flutter/material.dart';
import '../repositories/report_repository.dart';
import '../models/report_model.dart';

class ReportProvider extends ChangeNotifier {
  final ReportRepository _repository;
  Report? _dailyReport;
  Report? _weeklyReport;
  Report? _monthlyReport;
  bool _isLoading = false;
  String? _error;

  ReportProvider(this._repository);

  Report? get dailyReport => _dailyReport;
  Report? get weeklyReport => _weeklyReport;
  Report? get monthlyReport => _monthlyReport;
  bool get isLoading => _isLoading;
  String? get error => _error;

  Future<void> _loadReport(
    Future<Report?> Function() loader,
    void Function(Report?) setter,
  ) async {
    _isLoading = true;
    _error = null;
    notifyListeners();
    try {
      setter(await loader());
    } catch (e) {
      _error = e.toString();
    } finally {
      _isLoading = false;
      notifyListeners();
    }
  }

  Future<void> fetchDailyReport() =>
      _loadReport(_repository.fetchDailyReport, (r) => _dailyReport = r);

  Future<void> fetchWeeklyReport() =>
      _loadReport(_repository.fetchWeeklyReport, (r) => _weeklyReport = r);

  Future<void> fetchMonthlyReport() =>
      _loadReport(_repository.fetchMonthlyReport, (r) => _monthlyReport = r);

  Future<void> fetchAllReports() async {
    _isLoading = true;
    _error = null;
    notifyListeners();

    final errors = <String>[];
    await Future.wait([
      _repository.fetchDailyReport().then((r) => _dailyReport = r).catchError((Object e) {
        errors.add('daily: $e');
        return null;
      }),
      _repository.fetchWeeklyReport().then((r) => _weeklyReport = r).catchError((Object e) {
        errors.add('weekly: $e');
        return null;
      }),
      _repository.fetchMonthlyReport().then((r) => _monthlyReport = r).catchError((Object e) {
        errors.add('monthly: $e');
        return null;
      }),
    ]);

    _error = errors.isEmpty ? null : errors.join(' | ');
    _isLoading = false;
    notifyListeners();
  }
}
