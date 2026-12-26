import 'package:dio/dio.dart';
import 'package:google_sign_in/google_sign_in.dart';
import 'api_service.dart';

/// An expiring Firebase ID token, held in memory only during sign-in/onboarding.
class GoogleIdentity {
  final String idToken;
  final String email;
  final String name;
  const GoogleIdentity({required this.idToken, required this.email, required this.name});
}

class GoogleAuthService {
  // Public OAuth client identifiers (never service-account secrets).
  static const _client = String.fromEnvironment('GOOGLE_WEB_CLIENT_ID', defaultValue: '240515529205-vgn5qb9lnpiku1j4k8evefr35vntebkm.apps.googleusercontent.com');
  static const _apiKey = String.fromEnvironment('FIREBASE_WEB_API_KEY', defaultValue: 'AIzaSyCc5iDeto7n3g-3awb1S4gx_sKlpMZFiew');
  final GoogleSignIn _google = GoogleSignIn(serverClientId: _client, scopes: ['email']);
  final Dio _firebase = Dio(BaseOptions(connectTimeout: const Duration(seconds: 30), receiveTimeout: const Duration(seconds: 30)));

  Future<GoogleIdentity?> signIn() async {
    try {
      await _google.signOut();
      final account = await _google.signIn();
      if (account == null) return null;
      final googleToken = (await account.authentication).idToken;
      if (googleToken == null || googleToken.isEmpty) {
        throw ApiException(message: 'Google could not verify your account. Please try again.');
      }
      final response = await _firebase.post('https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp',
        queryParameters: {'key': _apiKey},
        data: {'postBody': Uri(queryParameters: {'id_token': googleToken, 'providerId': 'google.com'}).query,
          'requestUri': 'http://localhost', 'returnSecureToken': true, 'returnIdpCredential': true});
      final data = Map<String, dynamic>.from(response.data as Map);
      final token = data['idToken']?.toString() ?? '';
      if (token.isEmpty) throw ApiException(message: 'Google account verification could not be completed.');
      return GoogleIdentity(idToken: token, email: account.email, name: account.displayName ?? '');
    } on DioException {
      throw ApiException(message: 'Unable to connect to Firebase. Check your connection and try again.');
    } on ApiException {
      rethrow;
    } catch (_) {
      throw ApiException(message: 'Google sign-in could not be completed. Check that Google Play services and CarbonWise are up to date.');
    } finally {
      try { await _google.signOut(); } catch (_) { /* local session cleanup */ }
    }
  }
}
