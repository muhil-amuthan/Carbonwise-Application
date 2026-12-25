import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';
import 'package:provider/provider.dart';
import '../../core/theme/app_theme.dart';
import '../../models/schedule_model.dart';
import '../../providers/auth_provider.dart';
import '../../providers/device_provider.dart';
import '../../providers/prediction_provider.dart';
import '../../providers/schedule_provider.dart';

class SchedulerScreen extends StatefulWidget {
  const SchedulerScreen({super.key});

  @override
  State<SchedulerScreen> createState() => _SchedulerScreenState();
}

class _SchedulerScreenState extends State<SchedulerScreen> {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      final auth = context.read<AuthProvider>();
      if (!auth.isGuestMode) {
        context.read<ScheduleProvider>().loadSchedules();
        context.read<DeviceProvider>().fetchDevices();
      }
      context.read<PredictionProvider>().fetchPrediction24h();
    });
  }

  Future<void> _refresh() async {
    final auth = context.read<AuthProvider>();
    if (!auth.isGuestMode) {
      await Future.wait([
        context.read<ScheduleProvider>().loadSchedules(),
        context.read<DeviceProvider>().fetchDevices(),
      ]);
    }
    if (mounted) {
      await context.read<PredictionProvider>().fetchPrediction24h();
    }
  }

  @override
  Widget build(BuildContext context) {
    final auth = context.watch<AuthProvider>();
    final schedProvider = context.watch<ScheduleProvider>();
    final pred = context.watch<PredictionProvider>().prediction24h;
    final deviceMap = {
      for (final d in context.watch<DeviceProvider>().devices) d.id: d.name,
    };

    return Scaffold(
      backgroundColor: AppTheme.backgroundDark,
      appBar: AppBar(
        backgroundColor: AppTheme.surfaceDark,
        title: const Text('Appliance Scheduler'),
        actions: [
          if (!auth.isGuestMode)
            IconButton(
              icon: const Icon(Icons.refresh),
              onPressed: schedProvider.isLoading ? null : _refresh,
            ),
        ],
      ),
      floatingActionButton: auth.isGuestMode
          ? null
          : FloatingActionButton.extended(
              backgroundColor: AppTheme.primaryGreen,
              foregroundColor: AppTheme.backgroundDark,
              onPressed: _showCreateScheduleDialog,
              icon: const Icon(Icons.add_alarm),
              label: const Text('New Schedule',
                  style: TextStyle(fontWeight: FontWeight.w700)),
            ),
      body: auth.isGuestMode
          ? _buildGuestNotice()
          : RefreshIndicator(
              color: AppTheme.primaryGreen,
              onRefresh: _refresh,
              child: ListView(
                padding: const EdgeInsets.fromLTRB(16, 16, 16, 92),
                children: [
                  _buildForecastBanner(pred?.bestApplianceTime, pred?.isLive == true),
                  const SizedBox(height: 16),
                  if (schedProvider.error != null)
                    Container(
                      margin: const EdgeInsets.only(bottom: 12),
                      padding: const EdgeInsets.all(12),
                      decoration: BoxDecoration(
                        color: AppTheme.primaryRed.withValues(alpha: 0.14),
                        borderRadius: BorderRadius.circular(12),
                      ),
                      child: Text(schedProvider.error!,
                          style: const TextStyle(color: Colors.white)),
                    ),
                  if (schedProvider.isLoading && schedProvider.schedules.isEmpty)
                    const Padding(
                      padding: EdgeInsets.symmetric(vertical: 40),
                      child: Center(
                        child: CircularProgressIndicator(
                            color: AppTheme.primaryGreen),
                      ),
                    )
                  else if (schedProvider.schedules.isEmpty)
                    const Card(
                      child: Padding(
                        padding: EdgeInsets.all(20),
                        child: Text(
                          'No schedules saved yet. Register a device and tap "New Schedule" to persist an appliance schedule to the backend.',
                          textAlign: TextAlign.center,
                          style: TextStyle(color: Colors.white70),
                        ),
                      ),
                    )
                  else
                    ...schedProvider.schedules.map((s) => _buildScheduleCard(
                          s,
                          deviceMap[s.deviceId] ?? s.deviceId,
                        )),
                ],
              ),
            ),
    );
  }

  Widget _buildGuestNotice() {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(24),
        child: Card(
          child: Padding(
            padding: const EdgeInsets.all(20),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                const Icon(Icons.lock_outline,
                    color: AppTheme.primaryYellow, size: 40),
                const SizedBox(height: 10),
                const Text('Sign in required',
                    style: TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w700,
                        color: Colors.white)),
                const SizedBox(height: 6),
                const Text(
                  'Schedules are persisted in the backend database and are unavailable in demo/guest mode.',
                  textAlign: TextAlign.center,
                  style: TextStyle(color: Colors.white70),
                ),
                const SizedBox(height: 12),
                ElevatedButton(
                  onPressed: () => context.go('/login'),
                  child: const Text('Go to Sign In'),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildForecastBanner(String? window, bool isLive) {
    final hasWindow =
        window != null && window.isNotEmpty && window != 'Not available';
    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: AppTheme.surfaceDark,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(
          color: (isLive ? AppTheme.primaryGreen : AppTheme.primaryYellow)
              .withValues(alpha: 0.35),
        ),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(Icons.bolt,
              color: isLive ? AppTheme.primaryGreen : AppTheme.primaryYellow),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  hasWindow
                      ? 'Suggested Window: $window'
                      : 'Forecast window currently unavailable',
                  style: const TextStyle(
                      fontWeight: FontWeight.w700, color: Colors.white),
                ),
                const SizedBox(height: 2),
                Text(
                  isLive
                      ? 'Based on live grid forecast.'
                      : 'Derived from historical All-India National Grid RF proxy (not live telemetry).',
                  style: const TextStyle(fontSize: 11, color: Colors.white60),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildScheduleCard(Schedule s, String deviceName) {
    final isCancelled = s.status.toUpperCase() == 'CANCELLED';
    return Card(
      margin: const EdgeInsets.only(bottom: 10),
      child: ListTile(
        leading: Icon(
          s.isAiRecommended ? Icons.smart_toy : Icons.schedule,
          color: isCancelled
              ? Colors.white38
              : (s.isAiRecommended
                  ? AppTheme.primaryGreen
                  : AppTheme.primaryCyan),
        ),
        title: Text(
          '$deviceName • ${s.status}',
          style: TextStyle(
            fontWeight: FontWeight.w700,
            color: isCancelled ? Colors.white54 : Colors.white,
          ),
        ),
        subtitle: Text(
          '${s.startTime.toLocal()} → ${s.endTime.toLocal()}${s.estimatedCarbonSaving > 0 ? '\nEst. saving: ${s.estimatedCarbonSaving.toStringAsFixed(1)}%' : ''}',
          style: const TextStyle(fontSize: 11, color: Colors.white60),
        ),
        trailing: PopupMenuButton<String>(
          onSelected: (action) async {
            final p = context.read<ScheduleProvider>();
            if (action == 'cancel') {
              await p.updateStatus(s.id, 'CANCELLED');
            } else if (action == 'pending') {
              await p.updateStatus(s.id, 'PENDING');
            } else if (action == 'delete') {
              await p.deleteSchedule(s.id);
            }
          },
          itemBuilder: (_) => [
            if (!isCancelled)
              const PopupMenuItem(value: 'cancel', child: Text('Cancel')),
            if (isCancelled)
              const PopupMenuItem(value: 'pending', child: Text('Restore')),
            const PopupMenuItem(value: 'delete', child: Text('Delete')),
          ],
        ),
      ),
    );
  }

  void _showCreateScheduleDialog() {
    final devices = context.read<DeviceProvider>().devices;
    if (devices.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Add a real device first before creating a schedule.'),
          backgroundColor: AppTheme.primaryYellow,
        ),
      );
      return;
    }

    String selectedDeviceId = devices.first.id;
    DateTime start = DateTime.now().add(const Duration(hours: 1));
    DateTime end = start.add(const Duration(hours: 2));
    bool isAi = false;

    showDialog<void>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (context, setDlg) => AlertDialog(
          backgroundColor: AppTheme.cardDark,
          title: const Text('New Schedule', style: TextStyle(color: Colors.white)),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              DropdownButtonFormField<String>(
                initialValue: selectedDeviceId,
                dropdownColor: AppTheme.surfaceDark,
                decoration: const InputDecoration(labelText: 'Device'),
                items: devices
                    .map((d) => DropdownMenuItem(value: d.id, child: Text(d.name)))
                    .toList(),
                onChanged: (v) {
                  if (v != null) setDlg(() => selectedDeviceId = v);
                },
              ),
              const SizedBox(height: 12),
              ListTile(
                contentPadding: EdgeInsets.zero,
                title: const Text('Start Time'),
                subtitle: Text('${start.toLocal()}'.substring(0, 16)),
                trailing: TextButton(
                  onPressed: () async {
                    final t = await showTimePicker(
                      context: context,
                      initialTime: TimeOfDay.fromDateTime(start),
                    );
                    if (t != null) {
                      setDlg(() {
                        start = DateTime(start.year, start.month, start.day,
                            t.hour, t.minute);
                        if (!end.isAfter(start)) {
                          end = start.add(const Duration(hours: 1));
                        }
                      });
                    }
                  },
                  child: const Text('Pick'),
                ),
              ),
              ListTile(
                contentPadding: EdgeInsets.zero,
                title: const Text('End Time'),
                subtitle: Text('${end.toLocal()}'.substring(0, 16)),
                trailing: TextButton(
                  onPressed: () async {
                    final t = await showTimePicker(
                      context: context,
                      initialTime: TimeOfDay.fromDateTime(end),
                    );
                    if (t != null) {
                      setDlg(() {
                        end = DateTime(
                            end.year, end.month, end.day, t.hour, t.minute);
                      });
                    }
                  },
                  child: const Text('Pick'),
                ),
              ),
              CheckboxListTile(
                contentPadding: EdgeInsets.zero,
                value: isAi,
                title: const Text('Tag as AI-recommended window',
                    style: TextStyle(fontSize: 12)),
                onChanged: (v) => setDlg(() => isAi = v == true),
              ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(ctx),
              child: const Text('Cancel'),
            ),
            ElevatedButton(
              onPressed: () async {
                if (!end.isAfter(start)) {
                  ScaffoldMessenger.of(this.context).showSnackBar(
                    const SnackBar(
                        content: Text('End time must be after start time.')),
                  );
                  return;
                }
                final pred = this.context.read<PredictionProvider>().prediction24h;
                final created =
                    await this.context.read<ScheduleProvider>().createSchedule(
                          deviceId: selectedDeviceId,
                          startTime: start,
                          endTime: end,
                          isAiRecommended: isAi,
                          estimatedCarbonSaving: isAi
                              ? pred?.estimatedCarbonSavingPercent
                              : null,
                        );
                if (!ctx.mounted) return;
                Navigator.pop(ctx);
                if (!mounted) return;
                ScaffoldMessenger.of(this.context).showSnackBar(
                  SnackBar(
                    content: Text(created != null
                        ? 'Schedule saved to backend.'
                        : (this.context.read<ScheduleProvider>().error ??
                            'Failed to save schedule.')),
                    backgroundColor: created != null
                        ? AppTheme.primaryGreen
                        : AppTheme.primaryRed,
                  ),
                );
              },
              child: const Text('Save'),
            ),
          ],
        ),
      ),
    );
  }
}
