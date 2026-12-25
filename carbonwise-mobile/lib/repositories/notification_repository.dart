import '../services/api_service.dart';
import '../models/notification_model.dart';

class NotificationRepository {
  final ApiService _apiService;

  NotificationRepository(this._apiService);

  Future<List<CarbonNotification>> fetchNotifications() async {
    final response = await _apiService.get('/api/notifications');
    if (response.data is List) {
      return (response.data as List)
          .whereType<Map>()
          .map((e) => CarbonNotification.fromJson(Map<String, dynamic>.from(e)))
          .toList();
    }
    return const [];
  }

  Future<void> markAsRead(String notificationId) async {
    await _apiService.put('/api/notifications/$notificationId/read');
  }

  Future<void> markAllAsRead(List<CarbonNotification> current) async {
    for (final n in current.where((item) => !item.isRead)) {
      await markAsRead(n.id);
    }
  }

  Future<int> fetchUnreadCount() async {
    final notifications = await fetchNotifications();
    return notifications.where((n) => !n.isRead).length;
  }
}
