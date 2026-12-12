import { initializeTestEnvironment, assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, setDoc, getDoc, updateDoc, deleteDoc } from 'firebase/firestore';
import { readFileSync } from 'fs';

const env = await initializeTestEnvironment({
  projectId: 'trego-rules-test',
  firestore: { rules: readFileSync(process.argv[2], 'utf8'), host: '127.0.0.1', port: 8085 },
});
await env.clearFirestore();
await env.withSecurityRulesDisabled(async (ctx) => {
  const db = ctx.firestore();
  await setDoc(doc(db, 'users/alice'), { firstName: 'Alice', roles: ['USER'], subscriptionStatus: 'FREE' });
  await setDoc(doc(db, 'billing/USER_alice'), { status: 'none' });
  await setDoc(doc(db, 'clubs/c1'), { ownerId: 'bob', memberIds: ['bob'], joinCode: 'ABCD2345' });
  await setDoc(doc(db, 'runs/r1'), { userId: 'alice' });
  await setDoc(doc(db, 'users/bob'), { firstName: 'Bob', email: 'bob@example.com', phoneNumber: '+15550000' });
  await setDoc(doc(db, 'users/bob/runs/br1'), { route: [{ lat: 47.6, lng: -122.3 }] });
  await setDoc(doc(db, 'userProfiles/bob'), { medicalConditions: ['x'] });
  await setDoc(doc(db, 'social_posts/p1'), { authorId: 'bob', visibility: 'private' });
  await setDoc(doc(db, 'usernames/bob'), { uid: 'bob' });
  await setDoc(doc(db, 'device_tokens/t1'), { uid: 'bob' });
  await setDoc(doc(db, 'challenges/ch1'), { participants: ['alice'], status: 'active' });
  await setDoc(doc(db, 'challenges/ch2'), { participants: ['bob'], status: 'active' });
  await setDoc(doc(db, 'recipe_templates/t1'), { name: 'Oats' });
});
const alice = env.authenticatedContext('alice').firestore();
const anon = env.unauthenticatedContext().firestore();
let failed = 0;
async function check(name, p) {
  try { await p; console.log('PASS', name); } catch (e) { failed++; console.log('FAIL', name, e.message); }
}
await check('cannot write own billing record', assertFails(setDoc(doc(alice, 'billing/USER_alice'), { status: 'active' })));
await check('cannot read billing', assertFails(getDoc(doc(alice, 'billing/USER_alice'))));
await check('cannot add self to club', assertFails(updateDoc(doc(alice, 'clubs/c1'), { memberIds: ['bob', 'alice'] })));
await check('cannot read club join code', assertFails(getDoc(doc(alice, 'clubs/c1'))));
await check('cannot make self admin', assertFails(updateDoc(doc(alice, 'users/alice'), { roles: ['USER', 'ADMIN'] })));
await check('cannot set own subscriptionStatus', assertFails(updateDoc(doc(alice, 'users/alice'), { subscriptionStatus: 'PREMIUM' })));
await check('cannot extend trial', assertFails(updateDoc(doc(alice, 'users/alice'), { trialEndDate: '2099-01-01' })));
await check('cannot edit someone else', assertFails(setDoc(doc(alice, 'users/bob'), { firstName: 'x' })));
await check('can edit own profile', assertSucceeds(updateDoc(doc(alice, 'users/alice'), { firstName: 'Al' })));
await check('can read own user doc', assertSucceeds(getDoc(doc(alice, 'users/alice'))));
await check('cannot read someone else user doc', assertFails(getDoc(doc(alice, 'users/bob'))));
await check('cannot deactivate or reactivate self', assertFails(updateDoc(doc(alice, 'users/alice'), { isActive: true })));
await check('can use own subcollection', assertSucceeds(setDoc(doc(alice, 'users/alice/settings/a'), { x: 1 })));
await check('can save own run', assertSucceeds(setDoc(doc(alice, 'users/alice/runs/ar1'), { distance: 5 })));
await check('cannot read someone else runs', assertFails(getDoc(doc(alice, 'users/bob/runs/br1'))));
await check('cannot write into someone else subcollection', assertFails(setDoc(doc(alice, 'users/bob/achievements/a'), { x: 1 })));
await check('cannot read profiles (health data)', assertFails(getDoc(doc(alice, 'userProfiles/bob'))));
await check('cannot read posts directly', assertFails(getDoc(doc(alice, 'social_posts/p1'))));
await check('cannot claim a username directly', assertFails(setDoc(doc(alice, 'usernames/alice'), { uid: 'alice' })));
await check('cannot read device tokens', assertFails(getDoc(doc(alice, 'device_tokens/t1'))));
await check('cannot write top-level collections', assertFails(setDoc(doc(alice, 'runs/r2'), { userId: 'alice' })));
await check('can read own challenge', assertSucceeds(getDoc(doc(alice, 'challenges/ch1'))));
await check('cannot read others challenge', assertFails(getDoc(doc(alice, 'challenges/ch2'))));
await check('cannot create challenge', assertFails(setDoc(doc(alice, 'challenges/ch3'), { participants: ['alice'] })));
await check('can read recipe templates', assertSucceeds(getDoc(doc(alice, 'recipe_templates/t1'))));
await check('cannot write recipe templates', assertFails(setDoc(doc(alice, 'recipe_templates/t2'), { name: 'x' })));
await check('signed-out still blocked', assertFails(getDoc(doc(anon, 'runs/r1'))));
await check('cannot create own user doc with roles', assertFails(setDoc(doc(env.authenticatedContext('carol').firestore(), 'users/carol'), { roles: ['ADMIN'] })));
await check('can create own user doc', assertSucceeds(setDoc(doc(env.authenticatedContext('dave').firestore(), 'users/dave'), { firstName: 'Dave' })));
await check('can delete own user doc', assertSucceeds(deleteDoc(doc(alice, 'users/alice'))));
await env.cleanup();
console.log(failed ? `${failed} FAILED` : 'ALL PASSED');
process.exit(failed ? 1 : 0);
