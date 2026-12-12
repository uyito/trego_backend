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
await check('can read a user profile', assertSucceeds(getDoc(doc(alice, 'users/alice'))));
await check('can use own subcollection', assertSucceeds(setDoc(doc(alice, 'users/alice/settings/a'), { x: 1 })));
await check('other collections unchanged', assertSucceeds(setDoc(doc(alice, 'runs/r2'), { userId: 'alice' })));
await check('signed-out still blocked', assertFails(getDoc(doc(anon, 'runs/r1'))));
await check('cannot create own user doc with roles', assertFails(setDoc(doc(env.authenticatedContext('carol').firestore(), 'users/carol'), { roles: ['ADMIN'] })));
await check('can create own user doc', assertSucceeds(setDoc(doc(env.authenticatedContext('dave').firestore(), 'users/dave'), { firstName: 'Dave' })));
await check('can delete own user doc', assertSucceeds(deleteDoc(doc(alice, 'users/alice'))));
await env.cleanup();
console.log(failed ? `${failed} FAILED` : 'ALL PASSED');
process.exit(failed ? 1 : 0);
