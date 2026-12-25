import 'package:flutter/material.dart';
import 'package:provider/provider.dart';
import 'core/theme/app_theme.dart';
import 'services/api_service.dart';
import 'services/auth_service.dart';
import 'services/notification_service.dart';
import 'repositories/auth_repository.dart';
import 'repositories/carbon_repository.dart';
import 'repositories/device_repository.dart';
import 'repositories/prediction_repository.dart';
import 'repositories/sensor_repository.dart';
import 'repositories/report_repository.dart';
import 'repositories/notification_repository.dart';
import 'repositories/map_repository.dart';
import 'repositories/household_repository.dart';
import 'repositories/provider_repository.dart';
import 'repositories/schedule_repository.dart';
import 'providers/auth_provider.dart';
import 'providers/carbon_provider.dart';
import 'providers/device_provider.dart';
import 'providers/prediction_provider.dart';
import 'providers/sensor_provider.dart';
import 'providers/report_provider.dart';
import 'providers/notification_provider.dart';
import 'providers/map_provider.dart';
import 'providers/household_provider.dart';
import 'providers/external_data_provider.dart';
import 'providers/schedule_provider.dart';
import 'routes/app_router.dart';

void main() async {
  WidgetsFlutterBinding.ensureInitialized();

  FlutterError.onError = (FlutterErrorDetails details) {
    FlutterError.presentError(details);
  };

  // Initialize local notification service safely without throwing on unsupported platforms
  try {
    await NotificationService.instance.initialize();
  } catch (e) {
    debugPrint('NotificationService initialization skipped/failed: $e');
  }

  runApp(const CarbonWiseApp());
}

class CarbonWiseApp extends StatefulWidget {
  const CarbonWiseApp({super.key});

  @override
  State<CarbonWiseApp> createState() => _CarbonWiseAppState();
}

class _CarbonWiseAppState extends State<CarbonWiseApp> {
  late final ApiService _apiService;
  late final AuthService _authService;

  @override
  void initState() {
    super.initState();
    _apiService = ApiService();
    _authService = AuthService(_apiService);
  }

  @override
  Widget build(BuildContext context) {
    return MultiProvider(
      providers: [
        // Services
        Provider<ApiService>.value(value: _apiService),
        Provider<AuthService>.value(value: _authService),

        // Repositories
        Provider<AuthRepository>(create: (_) => AuthRepository(_authService)),
        Provider<CarbonRepository>(create: (_) => CarbonRepository(_apiService)),
        Provider<DeviceRepository>(create: (_) => DeviceRepository(_apiService)),
        Provider<PredictionRepository>(create: (_) => PredictionRepository(_apiService)),
        Provider<SensorRepository>(create: (_) => SensorRepository(_apiService)),
        Provider<ReportRepository>(create: (_) => ReportRepository(_apiService)),
        Provider<NotificationRepository>(create: (_) => NotificationRepository(_apiService)),
        Provider<MapRepository>(create: (_) => MapRepository(_apiService)),
        Provider<HouseholdRepository>(create: (_) => HouseholdRepository(_apiService)),
        Provider<ProviderRepository>(create: (_) => ProviderRepository(_apiService)),
        Provider<ScheduleRepository>(create: (_) => ScheduleRepository(_apiService)),

        // Providers
        ChangeNotifierProvider(create: (ctx) => AuthProvider(ctx.read<AuthRepository>())),
        ChangeNotifierProvider(create: (ctx) => CarbonProvider(ctx.read<CarbonRepository>())),
        ChangeNotifierProvider(create: (ctx) => DeviceProvider(ctx.read<DeviceRepository>())),
        ChangeNotifierProvider(create: (ctx) => PredictionProvider(ctx.read<PredictionRepository>())),
        ChangeNotifierProvider(create: (ctx) => SensorProvider(ctx.read<SensorRepository>())),
        ChangeNotifierProvider(create: (ctx) => ReportProvider(ctx.read<ReportRepository>())),
        ChangeNotifierProvider(create: (ctx) => NotificationProvider(ctx.read<NotificationRepository>())),
        ChangeNotifierProvider(create: (ctx) => MapProvider(ctx.read<MapRepository>())),
        ChangeNotifierProvider(create: (ctx) => HouseholdProvider(ctx.read<HouseholdRepository>())),
        ChangeNotifierProvider(create: (ctx) => ExternalDataProvider(ctx.read<ProviderRepository>())),
        ChangeNotifierProvider(create: (ctx) => ScheduleProvider(ctx.read<ScheduleRepository>())),
      ],
      child: MaterialApp.router(
        title: 'CarbonWise',
        debugShowCheckedModeBanner: false,
        theme: AppTheme.darkTheme,
        routerConfig: AppRouter.router,
      ),
    );
  }
}
