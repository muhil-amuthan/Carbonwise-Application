import 'package:flutter/material.dart';
import 'package:provider/provider.dart';
import '../../core/theme/app_theme.dart';
import '../../core/utils/helpers.dart';
import '../../models/prediction_model.dart';
import '../../providers/prediction_provider.dart';

class PredictionScreen extends StatefulWidget {
  const PredictionScreen({super.key});

  @override
  State<PredictionScreen> createState() => _PredictionScreenState();
}

class _PredictionScreenState extends State<PredictionScreen> {
  int _selectedHours = 24; // 6, 12, 24

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      context.read<PredictionProvider>().fetchAllPredictions();
    });
  }

  Prediction? _activePrediction(PredictionProvider provider) {
    if (_selectedHours == 6) return provider.prediction6h;
    if (_selectedHours == 12) return provider.prediction12h;
    return provider.prediction24h;
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppTheme.backgroundDark,
      appBar: AppBar(
        backgroundColor: AppTheme.surfaceDark,
        elevation: 0,
        title: const Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              'CARBON PREDICTION & FORECAST',
              style: TextStyle(fontSize: 14, fontWeight: FontWeight.w800, letterSpacing: 1.1, color: Colors.white),
            ),
            Text(
              'Random Forest Multi-Horizon Forecast',
              style: TextStyle(fontSize: 10, color: AppTheme.primaryGreen, fontWeight: FontWeight.w600),
            ),
          ],
        ),
        actions: [
          IconButton(
            icon: const Icon(Icons.refresh, color: Colors.white70),
            onPressed: () => context.read<PredictionProvider>().fetchAllPredictions(),
            tooltip: 'Refresh Forecast',
          ),
        ],
      ),
      body: Consumer<PredictionProvider>(
        builder: (context, provider, _) {
          final prediction = _activePrediction(provider);
          return SingleChildScrollView(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                _buildHorizonSelector(),
                const SizedBox(height: 12),
                _buildSourceDisclosureBanner(prediction),
                const SizedBox(height: 16),
                if (provider.isLoading && prediction == null)
                  _buildLoadingState()
                else if (prediction == null || prediction.dataPoints.isEmpty)
                  _buildUnavailableState(provider.error)
                else ...[
                  _buildMetricsOverview(prediction),
                  const SizedBox(height: 20),
                  _buildForecastChart(prediction),
                  const SizedBox(height: 20),
                  _buildBestWindowsSection(prediction),
                  const SizedBox(height: 20),
                  _buildRecommendationCard(prediction),
                ],
                const SizedBox(height: 24),
              ],
            ),
          );
        },
      ),
    );
  }

  Widget _buildHorizonSelector() {
    return Container(
      padding: const EdgeInsets.all(4),
      decoration: BoxDecoration(
        color: AppTheme.surfaceDark,
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: Colors.white.withOpacity(0.06)),
      ),
      child: Row(
        children: [
          _buildHorizonTab('6 HOURS', 6),
          _buildHorizonTab('12 HOURS', 12),
          _buildHorizonTab('24 HOURS', 24),
        ],
      ),
    );
  }

  Widget _buildHorizonTab(String label, int hours) {
    final isSelected = _selectedHours == hours;
    return Expanded(
      child: GestureDetector(
        onTap: () => setState(() => _selectedHours = hours),
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 200),
          padding: const EdgeInsets.symmetric(vertical: 10),
          decoration: BoxDecoration(
            color: isSelected ? AppTheme.primaryGreen : Colors.transparent,
            borderRadius: BorderRadius.circular(9),
          ),
          child: Text(
            label,
            textAlign: TextAlign.center,
            style: TextStyle(
              fontSize: 11,
              fontWeight: FontWeight.w800,
              letterSpacing: 0.5,
              color: isSelected ? AppTheme.backgroundDark : Colors.white60,
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildSourceDisclosureBanner(Prediction? prediction) {
    final isLive = prediction?.isLive ?? false;
    final scope = prediction?.gridScope ?? 'IN_NATIONAL_GRID_PROXY';
    final refTime = prediction?.referenceTimestamp;
    final refLabel = refTime != null
        ? 'Ref: ${Helpers.formatDate(refTime)} ${Helpers.formatTime(refTime)}'
        : 'Historical seed dataset';

    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
      decoration: BoxDecoration(
        color: (isLive ? AppTheme.primaryGreen : AppTheme.primaryYellow).withOpacity(0.1),
        borderRadius: BorderRadius.circular(10),
        border: Border.all(
          color: (isLive ? AppTheme.primaryGreen : AppTheme.primaryYellow).withOpacity(0.35),
        ),
      ),
      child: Row(
        children: [
          Icon(
            isLive ? Icons.sensors : Icons.info_outline,
            size: 16,
            color: isLive ? AppTheme.primaryGreen : AppTheme.primaryYellow,
          ),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              isLive
                  ? 'Live forecast feed • Scope: $scope'
                  : 'Forecast seeded from historical dataset (not live telemetry) • Scope: $scope • $refLabel',
              style: TextStyle(
                fontSize: 10.5,
                color: Colors.white.withOpacity(0.85),
                height: 1.3,
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildLoadingState() {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(32),
      decoration: BoxDecoration(
        color: AppTheme.surfaceDark,
        borderRadius: BorderRadius.circular(16),
      ),
      child: const Column(
        children: [
          CircularProgressIndicator(color: AppTheme.primaryGreen),
          SizedBox(height: 14),
          Text('Loading ML forecast...', style: TextStyle(color: Colors.white70, fontSize: 13)),
        ],
      ),
    );
  }

  Widget _buildUnavailableState(String? error) {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(24),
      decoration: BoxDecoration(
        color: AppTheme.surfaceDark,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: Colors.white.withOpacity(0.08)),
      ),
      child: Column(
        children: [
          const Icon(Icons.cloud_off_outlined, color: AppTheme.primaryYellow, size: 36),
          const SizedBox(height: 12),
          const Text(
            'Forecast Currently Unavailable',
            style: TextStyle(fontSize: 15, fontWeight: FontWeight.bold, color: Colors.white),
          ),
          const SizedBox(height: 6),
          Text(
            error ?? 'Could not retrieve predictions from the backend AI service.',
            textAlign: TextAlign.center,
            style: const TextStyle(color: Colors.white60, fontSize: 12, height: 1.4),
          ),
          const SizedBox(height: 16),
          ElevatedButton.icon(
            onPressed: () => context.read<PredictionProvider>().fetchAllPredictions(),
            icon: const Icon(Icons.refresh, size: 18),
            label: const Text('Retry'),
          ),
        ],
      ),
    );
  }

  Widget _buildMetricsOverview(Prediction prediction) {
    final points = prediction.dataPoints;
    final first = points.first;
    final lowest = points.reduce(
      (a, b) => a.predictedIntensity <= b.predictedIntensity ? a : b,
    );
    final savingPct = prediction.estimatedCarbonSavingPercent;
    final baseline = prediction.baselineIntensity;

    return Row(
      children: [
        Expanded(
          child: Container(
            padding: const EdgeInsets.all(14),
            decoration: BoxDecoration(
              color: AppTheme.surfaceDark,
              borderRadius: BorderRadius.circular(14),
              border: Border.all(color: Colors.white.withOpacity(0.06)),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  baseline != null ? 'WINDOW AVERAGE' : 'NEXT-HOUR FORECAST',
                  style: TextStyle(color: Colors.white.withOpacity(0.45), fontSize: 9.5, fontWeight: FontWeight.bold),
                ),
                const SizedBox(height: 6),
                Text(
                  '${(baseline ?? first.predictedIntensity).toStringAsFixed(0)} g',
                  style: const TextStyle(fontSize: 22, fontWeight: FontWeight.w800, color: Colors.white),
                ),
                const SizedBox(height: 2),
                Text('CO₂ / kWh', style: TextStyle(fontSize: 10, color: Colors.white.withOpacity(0.45))),
                const SizedBox(height: 6),
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                  decoration: BoxDecoration(color: Colors.white.withOpacity(0.08), borderRadius: BorderRadius.circular(6)),
                  child: Text(
                    Helpers.getCarbonStatus(baseline ?? first.predictedIntensity),
                    style: const TextStyle(color: Colors.white70, fontSize: 9.5, fontWeight: FontWeight.bold),
                  ),
                ),
              ],
            ),
          ),
        ),
        const SizedBox(width: 12),
        Expanded(
          child: Container(
            padding: const EdgeInsets.all(14),
            decoration: BoxDecoration(
              color: AppTheme.surfaceDark,
              borderRadius: BorderRadius.circular(14),
              border: Border.all(color: AppTheme.primaryGreen.withOpacity(0.3)),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const Text('PREDICTED LOW', style: TextStyle(color: AppTheme.primaryGreen, fontSize: 9.5, fontWeight: FontWeight.bold)),
                const SizedBox(height: 6),
                Text(
                  '${lowest.predictedIntensity.toStringAsFixed(0)} g',
                  style: const TextStyle(fontSize: 22, fontWeight: FontWeight.w800, color: AppTheme.primaryGreen),
                ),
                const SizedBox(height: 2),
                Text(
                  'CO₂ / kWh at ${Helpers.formatTime(lowest.time)}',
                  style: TextStyle(fontSize: 10, color: Colors.white.withOpacity(0.45)),
                ),
                const SizedBox(height: 6),
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                  decoration: BoxDecoration(color: AppTheme.primaryGreen.withOpacity(0.15), borderRadius: BorderRadius.circular(6)),
                  child: Text(
                    savingPct != null
                        ? '${savingPct >= 0 ? "↓" : "↑"} ${savingPct.abs().toStringAsFixed(1)}% vs avg'
                        : 'Forecast point',
                    style: const TextStyle(color: AppTheme.primaryGreen, fontSize: 9.5, fontWeight: FontWeight.bold),
                  ),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }

  Widget _buildForecastChart(Prediction prediction) {
    final points = prediction.dataPoints;
    final values = points.map((p) => p.predictedIntensity).toList();
    final minVal = values.reduce((a, b) => a < b ? a : b);
    final maxVal = values.reduce((a, b) => a > b ? a : b);
    final span = (maxVal - minVal).abs() < 1.0 ? 1.0 : (maxVal - minVal);

    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: AppTheme.surfaceDark,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: Colors.white.withOpacity(0.06)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              const Flexible(
                child: Text(
                  'FORECAST CURVE (gCO₂/kWh)',
                  style: TextStyle(fontSize: 12, fontWeight: FontWeight.w800, color: Colors.white),
                ),
              ),
              Row(
                children: [
                  _buildLegendItem('Low', AppTheme.primaryGreen),
                  const SizedBox(width: 8),
                  _buildLegendItem('Mid', AppTheme.primaryYellow),
                  const SizedBox(width: 8),
                  _buildLegendItem('High', Colors.redAccent),
                ],
              ),
            ],
          ),
          const SizedBox(height: 20),
          SizedBox(
            height: 150,
            child: SingleChildScrollView(
              scrollDirection: Axis.horizontal,
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.end,
                children: points.map((p) {
                  final normalized = (p.predictedIntensity - minVal) / span;
                  final color = normalized < 0.34
                      ? AppTheme.primaryGreen
                      : (normalized < 0.67 ? AppTheme.primaryYellow : Colors.redAccent);
                  final height = (normalized * 88.0) + 22.0;

                  return Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 6),
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.end,
                      children: [
                        Text(
                          p.predictedIntensity.toStringAsFixed(0),
                          style: TextStyle(fontSize: 9, fontWeight: FontWeight.bold, color: color),
                        ),
                        const SizedBox(height: 4),
                        Container(
                          width: 22,
                          height: height,
                          decoration: BoxDecoration(
                            color: color.withOpacity(0.85),
                            borderRadius: BorderRadius.circular(6),
                          ),
                        ),
                        const SizedBox(height: 6),
                        Text(
                          Helpers.formatTime(p.time),
                          style: const TextStyle(fontSize: 9, color: Colors.white54),
                        ),
                      ],
                    ),
                  );
                }).toList(),
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildLegendItem(String label, Color color) {
    return Row(
      children: [
        Container(width: 6, height: 6, decoration: BoxDecoration(color: color, shape: BoxShape.circle)),
        const SizedBox(width: 4),
        Text(label, style: const TextStyle(color: Colors.white54, fontSize: 9.5)),
      ],
    );
  }

  Widget _buildBestWindowsSection(Prediction prediction) {
    final savingText = prediction.estimatedCarbonSavingPercent != null
        ? '${prediction.estimatedCarbonSavingPercent!.toStringAsFixed(1)}% vs window avg'
        : 'Computed from forecast';

    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: AppTheme.surfaceDark,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: Colors.white.withOpacity(0.06)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Text('OPTIMAL OPERATING WINDOWS', style: TextStyle(fontSize: 13, fontWeight: FontWeight.w700, color: Colors.white)),
          const SizedBox(height: 12),
          _buildWindowCard(
            title: 'BEST EV CHARGING WINDOW (4H)',
            time: prediction.bestChargingTime,
            saving: savingText,
            detail: 'Lowest contiguous 4-hour average in the returned ${_selectedHours}h forecast.',
            color: AppTheme.primaryGreen,
            icon: Icons.ev_station,
          ),
          const SizedBox(height: 10),
          _buildWindowCard(
            title: 'BEST APPLIANCE WINDOW (2H)',
            time: prediction.bestApplianceTime,
            saving: prediction.modelType ?? 'RandomForest',
            detail: 'Lowest contiguous 2-hour average in the returned ${_selectedHours}h forecast.',
            color: AppTheme.primaryCyan,
            icon: Icons.power,
          ),
        ],
      ),
    );
  }

  Widget _buildWindowCard({
    required String title,
    required String time,
    required String saving,
    required String detail,
    required Color color,
    required IconData icon,
  }) {
    return Container(
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: AppTheme.cardDark,
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: color.withOpacity(0.3)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Icon(icon, size: 16, color: color),
              const SizedBox(width: 8),
              Text(title, style: TextStyle(fontSize: 10.5, fontWeight: FontWeight.w800, color: color, letterSpacing: 0.6)),
            ],
          ),
          const SizedBox(height: 6),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Flexible(
                child: Text(time, style: const TextStyle(fontSize: 13, fontWeight: FontWeight.bold, color: Colors.white)),
              ),
              Text(saving, style: TextStyle(fontSize: 11, fontWeight: FontWeight.bold, color: color)),
            ],
          ),
          const SizedBox(height: 4),
          Text(detail, style: TextStyle(fontSize: 11, color: Colors.white.withOpacity(0.65), height: 1.3)),
        ],
      ),
    );
  }

  Widget _buildRecommendationCard(Prediction prediction) {
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: AppTheme.surfaceDark,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: AppTheme.primaryGreen.withOpacity(0.2)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Row(
            children: [
              Icon(Icons.smart_toy, color: AppTheme.primaryGreen, size: 18),
              SizedBox(width: 8),
              Text('AI LOAD-SHIFTING DISPATCH', style: TextStyle(fontSize: 13, fontWeight: FontWeight.w800, color: Colors.white)),
            ],
          ),
          const SizedBox(height: 10),
          Text(
            prediction.recommendation,
            style: TextStyle(fontSize: 12, color: Colors.white.withOpacity(0.85), height: 1.4),
          ),
        ],
      ),
    );
  }
}
