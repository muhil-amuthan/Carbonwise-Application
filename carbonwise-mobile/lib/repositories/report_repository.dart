import 'package:shared_preferences/shared_preferences.dart';
import '../core/constants/app_constants.dart';
import '../services/api_service.dart';
import '../models/report_model.dart';

class ReportRepository {
  final ApiService _apiService;

  ReportRepository(this._apiService);

  Future<String?> _getUserId([String? explicit]) async {
    if (explicit != null && explicit.isNotEmpty) return explicit;
    final prefs = await SharedPreferences.getInstance();
    return prefs.getString(AppConstants.userIdKey);
  }

  Future<Report?> _fetchReport(String path, {String? userId}) async {
    final uid = await _getUserId(userId);
    final queryParams = (uid != null && uid.isNotEmpty) ? {'userId': uid} : null;
    try {
      final response = await _apiService.get(path, queryParameters: queryParams);
      if (response.data is Map) {
        return Report.fromJson(Map<String, dynamic>.from(response.data as Map));
      }
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 404) return null;
      rethrow;
    }
  }

  Future<Report?> fetchDailyReport({String? userId}) =>
      _fetchReport('/api/reports/daily', userId: userId);

  Future<Report?> fetchWeeklyReport({String? userId}) =>
      _fetchReport('/api/reports/weekly', userId: userId);

  Future<Report?> fetchMonthlyReport({String? userId}) =>
      _fetchReport('/api/reports/monthly', userId: userId);
}
