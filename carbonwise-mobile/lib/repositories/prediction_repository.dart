import '../services/api_service.dart';
import '../models/prediction_model.dart';

class PredictionRepository {
  final ApiService _apiService;

  PredictionRepository(this._apiService);

  Future<Prediction> _fetchWindow(int hours) async {
    final response = await _apiService.get('/api/prediction/${hours}h');
    if (response.data is Map) {
      return Prediction.fromJson(Map<String, dynamic>.from(response.data as Map));
    }
    throw ApiException(
      statusCode: response.statusCode,
      message: 'Unexpected prediction response format for ${hours}h window.',
    );
  }

  Future<Prediction> fetchPrediction1h() => _fetchWindow(1);

  Future<Prediction> fetchPrediction6h() => _fetchWindow(6);

  Future<Prediction> fetchPrediction12h() => _fetchWindow(12);

  Future<Prediction> fetchPrediction24h() => _fetchWindow(24);

  Future<List<Prediction>> fetchAllPredictions() {
    return Future.wait([
      fetchPrediction6h(),
      fetchPrediction12h(),
      fetchPrediction24h(),
    ]);
  }
}
