import 'package:flutter/material.dart';
import '../models/schedule_model.dart';
import '../repositories/schedule_repository.dart';

class ScheduleProvider extends ChangeNotifier {
  final ScheduleRepository _repository;

  List<Schedule> _schedules = [];
  bool _isLoading = false;
  bool _isSubmitting = false;
  String? _error;

  ScheduleProvider(this._repository);

  List<Schedule> get schedules => _schedules;
  bool get isLoading => _isLoading;
  bool get isSubmitting => _isSubmitting;
  String? get error => _error;

  Future<void> loadSchedules() async {
    _isLoading = true;
    _error = null;
    notifyListeners();
    try {
      _schedules = await _repository.fetchSchedules();
    } catch (e) {
      _error = e.toString();
    } finally {
      _isLoading = false;
      notifyListeners();
    }
  }

  Future<Schedule?> createSchedule({
    required String deviceId,
    required DateTime startTime,
    required DateTime endTime,
    bool isAiRecommended = false,
    double? estimatedCarbonSaving,
  }) async {
    _isSubmitting = true;
    _error = null;
    notifyListeners();
    try {
      final created = await _repository.createSchedule(
        deviceId: deviceId,
        startTime: startTime,
        endTime: endTime,
        isAiRecommended: isAiRecommended,
        estimatedCarbonSaving: estimatedCarbonSaving,
      );
      _schedules = [created, ..._schedules];
      return created;
    } catch (e) {
      _error = e.toString();
      return null;
    } finally {
      _isSubmitting = false;
      notifyListeners();
    }
  }

  Future<bool> updateStatus(String scheduleId, String status) async {
    _isSubmitting = true;
    _error = null;
    notifyListeners();
    try {
      final updated = await _repository.updateStatus(scheduleId, status);
      _schedules = _schedules
          .map((s) => s.id == scheduleId ? updated : s)
          .toList();
      return true;
    } catch (e) {
      _error = e.toString();
      return false;
    } finally {
      _isSubmitting = false;
      notifyListeners();
    }
  }

  Future<bool> deleteSchedule(String scheduleId) async {
    _isSubmitting = true;
    _error = null;
    notifyListeners();
    try {
      await _repository.deleteSchedule(scheduleId);
      _schedules = _schedules.where((s) => s.id != scheduleId).toList();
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
