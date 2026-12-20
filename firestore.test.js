const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write user profiles, preferences, conversations, or messages", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("preferences")
      .doc("voice")
      .get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      preferredLanguage: "English",
      setupCompleted: false,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated owner can create and partially update own profile while immutable and shadow fields are blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      preferredLanguage: "English",
      personality: "FRIENDLY",
      voiceName: "Aoede",
      setupCompleted: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      setupCompleted: true,
      preferredLanguage: "Bangla",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Future Alice",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Authenticated owner can create and update extended profile fields while invalid formats and cross-user writes fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      uid: ALICE_UID,
      displayName: "Alice Rahman",
      fullName: "Alice Rahman",
      username: "alice.rahman_1",
      email: "alice@example.com",
      phoneNumber: "+8801712345678",
      photoUrl: "https://firebasestorage.googleapis.com/v0/b/power-money-67db6.firebasestorage.app/o/users%2Falice_123%2Fprofile%2Favatar.jpg?alt=media&token=abc",
      bio: "AI researcher & MYRA companion explorer.",
      country: "Bangladesh",
      preferredLanguage: "Bangla",
      language: "Bangla",
      personality: "BALANCED",
      personalityMode: "DEFAULT",
      voiceName: "Aoede",
      setupCompleted: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Partial update on extended profile fields succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      fullName: "Alice R. Khan",
      displayName: "Alice R. Khan",
      bio: "Updated bio for MYRA profile",
      country: "Japan",
      language: "Japanese",
      preferredLanguage: "Japanese",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid username characters rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      username: "invalid handle with spaces!",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Oversized bio (> 300 chars) rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      bio: "a".repeat(301),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Changing immutable uid rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      uid: BOB_UID,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user profile overwrite denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      bio: "Hacked by Bob",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Authenticated owner can write voice and permission preferences while cross-user and invalid payloads fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  const voiceRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("preferences")
    .doc("voice");

  await assertSucceeds(
    voiceRef.set({
      userId: ALICE_UID,
      selectedVoice: "Puck",
      voiceCategory: "MALE",
      language: "Bangla",
      speakingSpeed: 1.0,
      personality: "FRIENDLY",
      personalityMode: "FRIENDLY",
      responseStyle: "NATURAL",
      emotionalStyle: "SUPPORTIVE",
      customPrompt: "Speak warm and natural.",
      interruptionEnabled: true,
      updatedAt: now,
    })
  );

  await assertSucceeds(voiceRef.get());

  // Cross-user read denied
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("preferences")
      .doc("voice")
      .get()
  );

  // Invalid category rejected
  await assertFails(
    voiceRef.set({
      userId: ALICE_UID,
      selectedVoice: "Puck",
      voiceCategory: "ROBOT",
      language: "English",
      speakingSpeed: 1.0,
      personality: "FRIENDLY",
      responseStyle: "NATURAL",
      emotionalStyle: "NEUTRAL",
      interruptionEnabled: true,
      updatedAt: now,
    })
  );

  const permsRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("preferences")
    .doc("permissions");

  await assertSucceeds(
    permsRef.set({
      userId: ALICE_UID,
      saveVoiceTranscripts: true,
      backgroundListeningOptIn: false,
      wakePhraseEnabled: true,
      onboardingStep: 15,
      updatedAt: now,
    })
  );

  await assertFails(
    permsRef.set({
      userId: ALICE_UID,
      saveVoiceTranscripts: true,
      backgroundListeningOptIn: false,
      wakePhraseEnabled: true,
      onboardingStep: 99,
      updatedAt: now,
    })
  );
});

test("Authenticated user cannot read or write another user's profile or conversations", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const now = new Date(Date.now() - 5000);
    await context.firestore().collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob",
      email: "bob@example.com",
      preferredLanguage: "English",
      setupCompleted: true,
      createdAt: now,
      updatedAt: now,
    });
    await context
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("conversations")
      .doc("conv_bob")
      .set({
        userId: BOB_UID,
        title: "Bob Secret",
        modelName: "gemini-3.1-flash-lite",
        createdAt: now,
        updatedAt: now,
      });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(aliceDb.collection("users").get());
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("conversations")
      .get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("conversations")
      .doc("conv_bob")
      .update({
        title: "Hijacked",
        updatedAt: new Date(Date.now() - 1000),
      })
  );
});

test("Authenticated owner can create, list, rename, and message conversations matching Kotlin payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const convRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations")
    .doc("conv_1");

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .orderBy("updatedAt", "desc")
      .get()
  );

  await assertSucceeds(
    convRef.set({
      userId: ALICE_UID,
      title: "Quantum Computing Chat",
      modelName: "gemini-3.1-flash-lite",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    convRef.update({
      title: "Quantum Overview",
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  const msgRef = convRef.collection("messages").doc("msg_1");
  await assertSucceeds(
    msgRef.set({
      userId: ALICE_UID,
      conversationId: "conv_1",
      role: "user",
      content: "Explain entanglement simply.",
      modelName: "gemini-3.1-flash-lite",
      hasImage: false,
      timestamp: new Date(Date.now() - 1500),
    })
  );

  await assertSucceeds(
    convRef
      .collection("messages")
      .orderBy("timestamp", "asc")
      .get()
  );

  await assertFails(
    convRef.collection("messages").doc("msg_bad").set({
      userId: ALICE_UID,
      conversationId: "conv_1",
      role: "system",
      content: "Injected",
      modelName: "gemini-3.1-flash-lite",
      timestamp: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_bad")
      .set({
        id: "conv_bad",
        userId: ALICE_UID,
        title: "Invalid ID key",
        modelName: "gemini-3.1-flash-lite",
        createdAt: created,
        updatedAt: created,
      })
  );
});

test("Authenticated owner can sync, update, and delete encrypted API keys while unauthenticated, cross-user, and invalid payloads fail", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  const aliceKeysRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("preferences")
    .doc("apiKeys");

  const validPayload = {
    userId: ALICE_UID,
    encryptedTextApiKey: "v1_base64_salt_iv_ciphertext_text",
    encryptedVoiceApiKey: "v1_base64_salt_iv_ciphertext_voice",
    maskedTextKey: "AIzaSy••••••••1234",
    maskedVoiceKey: "AIzaSy••••••••5678",
    textRoutingMode: "CUSTOM_USER_KEY",
    voiceRoutingMode: "CUSTOM_USER_KEY",
    textKeyStatus: "VERIFIED",
    voiceKeyStatus: "VALID_FORMAT",
    syncEnabled: true,
    keyVersion: 1,
    clientUpdatedAtMillis: Date.now() - 2000,
    updatedAt: now,
  };

  // Unauthenticated read & write denied
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("preferences").doc("apiKeys").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("preferences").doc("apiKeys").set(validPayload)
  );

  // Owner create & read succeed
  await assertSucceeds(aliceKeysRef.set(validPayload));
  await assertSucceeds(aliceKeysRef.get());

  // Owner update succeeds (both set overwrite and partial update)
  await assertSucceeds(
    aliceKeysRef.set({
      ...validPayload,
      encryptedVoiceApiKey: "",
      maskedVoiceKey: "Not set",
      voiceRoutingMode: "FIREBASE_AI_LOGIC",
      voiceKeyStatus: "NOT_CONFIGURED",
      clientUpdatedAtMillis: Date.now() - 1000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user read, write, and delete denied
  const bobViewOfAliceRef = bobDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("preferences")
    .doc("apiKeys");
  await assertFails(bobViewOfAliceRef.get());
  await assertFails(bobViewOfAliceRef.set({ ...validPayload, userId: ALICE_UID }));
  await assertFails(bobViewOfAliceRef.delete());

  // Invalid routing mode enum rejected
  await assertFails(
    aliceKeysRef.set({
      ...validPayload,
      textRoutingMode: "UNKNOWN_MODE",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Invalid key status enum rejected
  await assertFails(
    aliceKeysRef.set({
      ...validPayload,
      textKeyStatus: "HACKED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Ghost field rejected
  await assertFails(
    aliceKeysRef.set({
      ...validPayload,
      plaintextApiKey: "AIzaSecret",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Oversized encrypted key (> 2048) rejected
  await assertFails(
    aliceKeysRef.set({
      ...validPayload,
      encryptedTextApiKey: "x".repeat(2049),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceKeysRef.set({
      ...validPayload,
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Owner delete succeeds
  await assertSucceeds(aliceKeysRef.delete());
});

test("Verified email user can create, read, update profile and subcollections using normalized email as document ID", async () => {
  const ALICE_EMAIL = "alice@gmail.com";
  const BOB_EMAIL = "bob@gmail.com";
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL, email_verified: true })
    .firestore();
  const unverifiedAliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: false })
    .firestore();
  const now = new Date(Date.now() - 5000);

  // Unverified email cannot create or read email-keyed user document
  await assertFails(
    unverifiedAliceDb.collection("users").doc(ALICE_EMAIL).set({
      userId: ALICE_UID,
      uid: ALICE_UID,
      displayName: "Alice",
      email: ALICE_EMAIL,
      preferredLanguage: "English",
      setupCompleted: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Verified email owner can create profile under normalized email document ID with permanent UID fields
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_EMAIL).set({
      userId: ALICE_UID,
      uid: ALICE_UID,
      displayName: "Alice Verified",
      fullName: "Alice Verified",
      email: ALICE_EMAIL,
      preferredLanguage: "English",
      language: "English",
      setupCompleted: true,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_EMAIL).get());

  // Spoofing another email inside the email doc is rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_EMAIL).update({
      email: BOB_EMAIL,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Uppercase email doc ID is rejected (must be normalized lowercase)
  await assertFails(
    aliceDb.collection("users").doc("Alice@gmail.com").set({
      userId: ALICE_UID,
      uid: ALICE_UID,
      displayName: "Alice Upper",
      email: "Alice@gmail.com",
      preferredLanguage: "English",
      setupCompleted: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Immutable UID and createdAt cannot be modified
  await assertFails(
    aliceDb.collection("users").doc(ALICE_EMAIL).update({
      uid: BOB_UID,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_EMAIL).update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Listing /users remains forbidden
  await assertFails(aliceDb.collection("users").get());

  // Cross-user read/write/delete denied on email doc ID
  await assertFails(bobDb.collection("users").doc(ALICE_EMAIL).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_EMAIL).update({
      displayName: "Bob Hijack",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_EMAIL).delete());

  // Preferences, conversations, and messages work under email doc ID while userId remains permanent UID
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_EMAIL).collection("preferences").doc("voice").set({
      userId: ALICE_UID,
      selectedVoice: "Aoede",
      voiceCategory: "FEMALE",
      language: "English",
      speakingSpeed: 1.0,
      personality: "FRIENDLY",
      responseStyle: "NATURAL",
      emotionalStyle: "SUPPORTIVE",
      interruptionEnabled: true,
      updatedAt: now,
    })
  );
  const convRef = aliceDb.collection("users").doc(ALICE_EMAIL).collection("conversations").doc("conv_email_1");
  await assertSucceeds(
    convRef.set({
      userId: ALICE_UID,
      title: "Email Keyed Chat",
      modelName: "gemini-3.1-flash-lite",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    convRef.collection("messages").doc("msg_email_1").set({
      userId: ALICE_UID,
      conversationId: "conv_email_1",
      role: "user",
      content: "Hello from email doc",
      modelName: "gemini-3.1-flash-lite",
      hasImage: false,
      timestamp: now,
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_EMAIL).collection("conversations").doc("conv_email_1").get()
  );
});

test("Legacy UID and email-change self-migration allowed only for matching permanent UID while cross-user migration is blocked", async () => {
  const OLD_EMAIL = "alice.old@gmail.com";
  const NEW_EMAIL = "alice.new@gmail.com";
  const now = new Date(Date.now() - 10000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(OLD_EMAIL).set({
      userId: ALICE_UID,
      uid: ALICE_UID,
      displayName: "Alice Old",
      email: OLD_EMAIL,
      preferredLanguage: "Bangla",
      setupCompleted: true,
      createdAt: now,
      updatedAt: now,
    });
    await db.collection("users").doc(OLD_EMAIL).collection("preferences").doc("voice").set({
      userId: ALICE_UID,
      selectedVoice: "Puck",
      voiceCategory: "MALE",
      language: "Bangla",
      speakingSpeed: 1.0,
      personality: "FRIENDLY",
      responseStyle: "NATURAL",
      emotionalStyle: "SUPPORTIVE",
      interruptionEnabled: true,
      updatedAt: now,
    });
    await db.collection("users").doc(OLD_EMAIL).collection("conversations").doc("conv_old").set({
      userId: ALICE_UID,
      title: "Old Thread",
      modelName: "gemini-3.1-flash-lite",
      createdAt: now,
      updatedAt: now,
    });
  });

  const aliceNewDb = testEnv
    .authenticatedContext(ALICE_UID, { email: NEW_EMAIL, email_verified: true })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: "bob@gmail.com", email_verified: true })
    .firestore();

  // Same UID can read old email doc + subcollections, copy to new email doc, and delete old doc after verification
  await assertSucceeds(aliceNewDb.collection("users").doc(OLD_EMAIL).get());
  await assertSucceeds(
    aliceNewDb.collection("users").doc(OLD_EMAIL).collection("preferences").doc("voice").get()
  );
  await assertSucceeds(
    aliceNewDb.collection("users").doc(OLD_EMAIL).collection("conversations").get()
  );

  // Create new email doc preserving UID and createdAt
  await assertSucceeds(
    aliceNewDb.collection("users").doc(NEW_EMAIL).set({
      userId: ALICE_UID,
      uid: ALICE_UID,
      displayName: "Alice Old",
      email: NEW_EMAIL,
      preferredLanguage: "Bangla",
      setupCompleted: true,
      createdAt: now,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user attempt to read or delete Alice's old doc is strictly denied
  await assertFails(bobDb.collection("users").doc(OLD_EMAIL).get());
  await assertFails(bobDb.collection("users").doc(OLD_EMAIL).delete());
  await assertFails(
    bobDb.collection("users").doc(OLD_EMAIL).collection("conversations").get()
  );

  // Alice can delete her old subcollections and old doc once migrated
  await assertSucceeds(
    aliceNewDb.collection("users").doc(OLD_EMAIL).collection("preferences").doc("voice").delete()
  );
  await assertSucceeds(
    aliceNewDb.collection("users").doc(OLD_EMAIL).collection("conversations").doc("conv_old").delete()
  );
  await assertSucceeds(aliceNewDb.collection("users").doc(OLD_EMAIL).delete());
});


