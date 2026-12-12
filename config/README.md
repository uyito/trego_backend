# Firebase Configuration

This directory contains Firebase configuration files for the Trego backend.

## Setup Instructions

1. **Generate Firebase Service Account Key**
   - Go to [Firebase Console](https://console.firebase.google.com/)
   - Select your project
   - Go to Project Settings → Service Accounts
   - Click "Generate new private key"
   - Download the JSON file

2. **Place the Firebase Credentials**
   - Save the downloaded JSON file as `firebase-credentials.json` in this directory
   - The file should look like the sample provided in `firebase-credentials-sample.json`

3. **Configure Environment Variables**
   - Copy `.env.example` to `.env` in the backend root directory
   - Update the `FIREBASE_PROJECT_ID` with your actual project ID
   - Ensure `FIREBASE_CREDENTIALS_PATH` points to `./config/firebase-credentials.json`

## Security Notes

- **Never commit** `firebase-credentials.json` to version control
- The actual credentials file is excluded in `.gitignore`
- Use environment variables for sensitive configuration
- In production, consider using cloud-native credential management

## Firebase Services Required

Make sure these services are enabled in your Firebase project:

- **Authentication** - For user sign-in/sign-up
- **Firestore Database** - For data storage
- **Cloud Storage** - For file uploads (optional)

## Firestore Security Rules

The rules are in `firestore.rules` at the repository root. Deploy them with the Firebase CLI:

```bash
firebase deploy --only firestore:rules --project <your-firebase-project-id>
```

They keep `billing/**` and `clubs/**` server-only and stop a user from changing `roles`,
`subscriptionStatus`, `subscriptionId` or `trialEndDate` on their own `users/{uid}` document,
so nobody can mark themselves as paid from the app. Other collections keep the earlier
behaviour (any signed-in user). The backend uses the Admin SDK, which is not affected by rules.

Do not use a catch-all `match /{document=**} { allow read, write: if request.auth != null; }`:
Firestore allows a request if any matching rule allows it, so a catch-all like that overrides
every restriction above.

To check the rules locally against the Firestore emulator:

```bash
cd config/firestore-rules-test && npm install && npm test
```

## Testing Firebase Connection

Once configured, test your Firebase connection:

```bash
# Run the application
./mvnw spring-boot:run

# Check health endpoint (should show Firebase status)
curl http://localhost:8080/actuator/health
```