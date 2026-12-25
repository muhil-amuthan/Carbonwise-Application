import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';
import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';
import 'package:provider/provider.dart';
import '../../core/theme/app_theme.dart';
import '../../models/report_model.dart';
import '../../providers/auth_provider.dart';
import '../../providers/report_provider.dart';

class ReportsScreen extends StatefulWidget {
  const ReportsScreen({super.key});

  @override
  State<ReportsScreen> createState() => _ReportsScreenState();
}

class _ReportsScreenState extends State<ReportsScreen> {
  int _selectedPeriod = 2; // 0=Daily, 1=Weekly, 2=Monthly

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      if (!context.read<AuthProvider>().isGuestMode) {
        context.read<ReportProvider>().fetchAllReports();
      }
    });
  }

  Report? _selectedReport(ReportProvider p) {
    if (_selectedPeriod == 0) return p.dailyReport;
    if (_selectedPeriod == 1) return p.weeklyReport;
    return p.monthlyReport;
  }

  String _periodLabel() {
    if (_selectedPeriod == 0) return 'DAILY';
    if (_selectedPeriod == 1) return 'WEEKLY';
    return 'MONTHLY';
  }

  @override
  Widget build(BuildContext context) {
    final auth = context.watch<AuthProvider>();
    final rp = context.watch<ReportProvider>();
    final report = _selectedReport(rp);

    return Scaffold(
      backgroundColor: AppTheme.backgroundDark,
      appBar: AppBar(
        backgroundColor: AppTheme.surfaceDark,
        title: const Text('Carbon Reports'),
        actions: [
          if (!auth.isGuestMode)
            IconButton(
              icon: const Icon(Icons.refresh),
              onPressed: rp.isLoading ? null : rp.fetchAllReports,
            ),
          if (report != null)
            IconButton(
              icon: const Icon(Icons.picture_as_pdf,
                  color: AppTheme.primaryGreen),
              tooltip: 'Export PDF',
              onPressed: () => _exportRealPdf(report),
            ),
        ],
      ),
      body: auth.isGuestMode
          ? Center(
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
                        const Text(
                          'Sign in to load real carbon reports from the backend.',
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
            )
          : RefreshIndicator(
              color: AppTheme.primaryGreen,
              onRefresh: rp.fetchAllReports,
              child: ListView(
                padding: const EdgeInsets.all(16),
                children: [
                  Row(
                    children: [
                      for (final pair in const [
                        (0, 'Daily'),
                        (1, 'Weekly'),
                        (2, 'Monthly'),
                      ])
                        Padding(
                          padding: const EdgeInsets.only(right: 8),
                          child: ChoiceChip(
                            label: Text(pair.$2),
                            selected: _selectedPeriod == pair.$1,
                            selectedColor:
                                AppTheme.primaryGreen.withValues(alpha: 0.25),
                            onSelected: (_) =>
                                setState(() => _selectedPeriod = pair.$1),
                          ),
                        ),
                    ],
                  ),
                  const SizedBox(height: 14),
                  if (rp.isLoading && report == null)
                    const Padding(
                      padding: EdgeInsets.symmetric(vertical: 40),
                      child: Center(
                        child: CircularProgressIndicator(
                            color: AppTheme.primaryGreen),
                      ),
                    )
                  else if (rp.error != null && report == null)
                    Card(
                      child: Padding(
                        padding: const EdgeInsets.all(20),
                        child: Column(
                          children: [
                            const Icon(Icons.error_outline,
                                color: AppTheme.primaryRed, size: 36),
                            const SizedBox(height: 8),
                            Text(rp.error!,
                                textAlign: TextAlign.center,
                                style: const TextStyle(color: Colors.white70)),
                            const SizedBox(height: 12),
                            ElevatedButton(
                              onPressed: rp.fetchAllReports,
                              child: const Text('Retry'),
                            ),
                          ],
                        ),
                      ),
                    )
                  else if (report == null)
                    Card(
                      child: Padding(
                        padding: const EdgeInsets.all(20),
                        child: Text(
                          'No ${_periodLabel()} report is stored in the backend yet. Log household electricity readings or wait for report generation. No sample or fabricated figures are displayed.',
                          textAlign: TextAlign.center,
                          style: const TextStyle(color: Colors.white70),
                        ),
                      ),
                    )
                  else ...[
                    _buildReportCard(report),
                    const SizedBox(height: 16),
                    if (report.deviceStatistics.isNotEmpty)
                      _buildDeviceStats(report.deviceStatistics),
                    const SizedBox(height: 16),
                    SizedBox(
                      width: double.infinity,
                      height: 48,
                      child: ElevatedButton.icon(
                        onPressed: () => _exportRealPdf(report),
                        icon: const Icon(Icons.download),
                        label: Text('Export ${_periodLabel()} Report PDF'),
                      ),
                    ),
                  ],
                ],
              ),
            ),
    );
  }

  Widget _buildReportCard(Report r) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              '${r.type} REPORT',
              style: const TextStyle(
                  fontSize: 13,
                  fontWeight: FontWeight.w800,
                  color: Colors.white),
            ),
            const SizedBox(height: 4),
            Text(
              '${r.startDate.toLocal()}'.substring(0, 10) +
                  ' → ' +
                  '${r.endDate.toLocal()}'.substring(0, 10),
              style: const TextStyle(fontSize: 11, color: Colors.white60),
            ),
            const SizedBox(height: 14),
            Row(
              children: [
                Expanded(
                  child: _metric(
                    'Carbon Used',
                    '${r.totalCarbonUsed.toStringAsFixed(2)} kg CO₂e',
                    Colors.white,
                  ),
                ),
                Expanded(
                  child: _metric(
                    'Carbon Saved',
                    '${r.totalCarbonSaved.toStringAsFixed(2)} kg CO₂e',
                    AppTheme.primaryGreen,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 10),
            Row(
              children: [
                Expanded(
                  child: _metric(
                    'Electricity',
                    '${r.totalElectricityUsed.toStringAsFixed(2)} kWh',
                    AppTheme.primaryCyan,
                  ),
                ),
                Expanded(
                  child: _metric(
                    'Renewable Share',
                    '${r.renewablePercentage.toStringAsFixed(1)}%',
                    AppTheme.primaryYellow,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 8),
            Text('Devices recorded: ${r.deviceCount}',
                style: const TextStyle(fontSize: 11, color: Colors.white60)),
          ],
        ),
      ),
    );
  }

  Widget _buildDeviceStats(List<DeviceStatistic> stats) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text('DEVICE BREAKDOWN',
                style: TextStyle(
                    fontSize: 12,
                    fontWeight: FontWeight.w800,
                    color: Colors.white)),
            const SizedBox(height: 10),
            ...stats.map((d) => Padding(
                  padding: const EdgeInsets.symmetric(vertical: 6),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text(d.deviceName,
                            style: const TextStyle(
                                color: Colors.white,
                                fontWeight: FontWeight.w600,
                                fontSize: 12)),
                      ),
                      Text('${d.electricityUsed.toStringAsFixed(1)} kWh',
                          style: const TextStyle(
                              color: Colors.white60, fontSize: 11)),
                      const SizedBox(width: 10),
                      Text('${d.carbonUsed.toStringAsFixed(2)} kg',
                          style: const TextStyle(
                              color: AppTheme.primaryCyan, fontSize: 11)),
                    ],
                  ),
                )),
          ],
        ),
      ),
    );
  }

  Widget _metric(String label, String value, Color color) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(label,
            style: const TextStyle(fontSize: 10, color: Colors.white60)),
        const SizedBox(height: 2),
        Text(value,
            style: TextStyle(
                fontSize: 15, fontWeight: FontWeight.w800, color: color)),
      ],
    );
  }

  Future<void> _exportRealPdf(Report r) async {
    final now = DateTime.now().toIso8601String().substring(0, 10);
    final fileName = 'CarbonWise_${r.type}_Report_$now.pdf';
    final bytes = _buildPdfBytes(r);
    try {
      final file = File('${Directory.systemTemp.path}/$fileName');
      await file.writeAsBytes(bytes);
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text('Saved $fileName (${(bytes.length / 1024).toStringAsFixed(1)} KB) at ${file.path}'),
          backgroundColor: AppTheme.primaryGreen,
        ),
      );
    } catch (e) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text('Failed to write PDF: $e'),
          backgroundColor: AppTheme.primaryRed,
        ),
      );
    }
  }

  Uint8List _buildPdfBytes(Report r) {
    String escPdf(String s) => s.replaceAll('(', '[').replaceAll(')', ']');
    final lines = [
      'CARBONWISE - ${escPdf(r.type)} CARBON REPORT',
      'Report ID: ${escPdf(r.id)}',
      'Period: ${r.startDate.toIso8601String().substring(0, 10)} to ${r.endDate.toIso8601String().substring(0, 10)}',
      'Total Carbon Used: ${r.totalCarbonUsed.toStringAsFixed(2)} kg CO2e',
      'Total Carbon Saved: ${r.totalCarbonSaved.toStringAsFixed(2)} kg CO2e',
      'Total Electricity Used: ${r.totalElectricityUsed.toStringAsFixed(2)} kWh',
      'Renewable Percentage: ${r.renewablePercentage.toStringAsFixed(1)}%',
      'Device Count: ${r.deviceCount}',
      'Source: CarbonWise backend reports table (no fabricated metrics).',
    ];
    final buf = StringBuffer('BT\n/F1 12 Tf\n50 780 Td\n');
    for (int i = 0; i < lines.length; i++) {
      if (i > 0) buf.write('0 -20 Td\n');
      buf.write('(${lines[i]}) Tj\n');
    }
    buf.write('ET\n');
    final streamBytes = utf8.encode(buf.toString());
    final header = utf8.encode('%PDF-1.4\n');
    final obj1 = utf8.encode('1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n');
    final obj2 = utf8.encode('2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n');
    final obj3 = utf8.encode('3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>\nendobj\n');
    final obj4H = utf8.encode('4 0 obj\n<< /Length ${streamBytes.length} >>\nstream\n');
    final obj4F = utf8.encode('\nendstream\nendobj\n');
    final obj5 = utf8.encode('5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n');
    final o1 = header.length;
    final o2 = o1 + obj1.length;
    final o3 = o2 + obj2.length;
    final o4 = o3 + obj3.length;
    final o5 = o4 + obj4H.length + streamBytes.length + obj4F.length;
    final xrefOff = o5 + obj5.length;
    final xref = utf8.encode(
      'xref\n0 6\n0000000000 65535 f \n'
      '${o1.toString().padLeft(10, '0')} 00000 n \n'
      '${o2.toString().padLeft(10, '0')} 00000 n \n'
      '${o3.toString().padLeft(10, '0')} 00000 n \n'
      '${o4.toString().padLeft(10, '0')} 00000 n \n'
      '${o5.toString().padLeft(10, '0')} 00000 n \n'
      'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n$xrefOff\n%%EOF\n',
    );
    return (BytesBuilder()
          ..add(header)
          ..add(obj1)
          ..add(obj2)
          ..add(obj3)
          ..add(obj4H)
          ..add(streamBytes)
          ..add(obj4F)
          ..add(obj5)
          ..add(xref))
        .toBytes();
  }
}
