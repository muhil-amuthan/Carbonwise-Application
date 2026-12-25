import '../models/schedule_model.dart';
import '../services/api_service.dart';

class ScheduleRepository {
  final ApiService _apiService;

  ScheduleRepository(this._apiService);

  Future<List<Schedule>> fetchSchedules() async {
    final resp = await _apiService.get('/api/schedule');
    if (resp.data is List) {
      return (resp.data as List)
          .whereType<Map>()
          .map((e) => Schedule.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }

  Future<Schedule> createSchedule({
    required String deviceId,
    required DateTime startTime,
    required DateTime endTime,
    bool isAiRecommended = false,
    double? estimatedCarbonSaving,
  }) async {
    String fmt(DateTime dt) {
      String two(int n) => n.toString().padLeft(2, '0');
      return '${dt.year}-${two(dt.month)}-${two(dt.day)}T${two(dt.hour)}:${two(dt.minute)}:00';
    }

    final resp = await _apiService.post('/api/schedule', data: {
      'deviceId': deviceId,
      'startTime': fmt(startTime),
      'endTime': fmt(endTime),
      'isAiRecommended': isAiRecommended,
      if (estimatedCarbonSaving != null)
        'estimatedCarbonSaving': estimatedCarbonSaving,
    });
    return Schedule.fromJson(Map<String, dynamic>.from(resp.data as Map));
  }

  Future<Schedule> updateStatus(String scheduleId, String status) async {
    final resp = await _apiService.put(
      '/api/schedule/$scheduleId',
      data: {'status': status},
    );
    return Schedule.fromJson(Map<String, dynamic>.from(resp.data as Map));
  }

  Future<void> deleteSchedule(String scheduleId) async {
    await _apiService.delete('/api/schedule/$scheduleId');
  }
}
