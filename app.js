/* ==========================================================================
   IPL CRICKET HUB & LIVE AUCTION ARENA - JAVASCRIPT ENGINE
   ========================================================================== */

// --- FIREBASE CONFIGURATION ---
const firebaseConfig = {
  apiKey: "AIzaSyB4pVlLo8m9qQdnuMabs_a_HJim4VhcOQY",
  authDomain: "cricket-auction-app-24750.firebaseapp.com",
  databaseURL: "https://cricket-auction-app-24750-default-rtdb.firebaseio.com",
  projectId: "cricket-auction-app-24750",
  storageBucket: "cricket-auction-app-24750.firebasestorage.app",
  appId: "1:5995891908:web:6a73cc27676422bdbe8d91"
};

// Initialize Firebase App, Auth & Realtime Database safely
try {
  if (typeof firebase !== 'undefined' && firebase.initializeApp) {
    if (!firebase.apps || !firebase.apps.length) {
      firebase.initializeApp(firebaseConfig);
    }
  }
} catch (e) {
  console.warn("Firebase initialization warning:", e);
}

const auth = (typeof firebase !== 'undefined' && firebase.auth) ? firebase.auth() : null;
const db = (typeof firebase !== 'undefined' && firebase.database) ? firebase.database() : null;

// Authenticate anonymously so Firebase rules with auth != null pass without email warnings
if (auth) {
  auth.signInAnonymously().then(() => {
    console.log("Firebase Anonymous Auth connected successfully.");
  }).catch(err => {
    console.warn("Firebase Anonymous Auth notice:", err);
  });
}

// --- STATE STORE ---
let state = {
  tournaments: [],
  teams: [],
  players: [],
  bids: [],
  matches: [],
  ballRecords: [],
  activeTournamentId: null,
  activePlayerId: null,
  activeMatchId: null,
  currentUser: {
    role: "ADMIN_AUCTIONEER", // ADMIN_AUCTIONEER, TEAM_CAPTAIN, SCORER, SPECTATOR
    assignedTeamId: null
  },
  timerSeconds: 15,
  auctionState: {}
};

// --- THEME ENGINE ---
function toggleWebTheme() {
  const isLight = document.body.classList.toggle("light-theme");
  const btn = document.getElementById("themeToggleBtn");
  if (btn) {
    btn.innerText = isLight ? "🌙 Dark" : "☀️ Light";
  }
  try {
    localStorage.setItem("cricket_web_theme", isLight ? "light" : "dark");
  } catch (_e) {}
}

function initWebTheme() {
  try {
    const saved = localStorage.getItem("cricket_web_theme");
    const btn = document.getElementById("themeToggleBtn");
    if (saved === "light") {
      document.body.classList.add("light-theme");
      if (btn) btn.innerText = "🌙 Dark";
    } else {
      document.body.classList.remove("light-theme");
      if (btn) btn.innerText = "☀️ Light";
    }
  } catch (_e) {}
}

// --- BROWSER DEVICE ID & TOURNAMENT ISOLATION ENGINE ---
function getBrowserDeviceId() {
  let id = localStorage.getItem("cricket_browser_device_id");
  if (!id) {
    id = "browser_" + Date.now().toString(36) + "_" + Math.random().toString(36).substring(2, 9);
    localStorage.setItem("cricket_browser_device_id", id);
  }
  return id;
}

function getMyTournamentIds() {
  try {
    const raw = localStorage.getItem("cricket_my_tournaments");
    if (raw) {
      const parsed = JSON.parse(raw);
      if (Array.isArray(parsed)) return parsed;
    }
  } catch (_e) {}
  return [];
}

function registerMyTournament(tourneyId) {
  if (!tourneyId) return;
  const list = getMyTournamentIds();
  if (!list.includes(tourneyId)) {
    list.push(tourneyId);
    try {
      localStorage.setItem("cricket_my_tournaments", JSON.stringify(list));
    } catch (_e) {}
  }
  const deviceId = getBrowserDeviceId();
  try {
    db.ref("v2/devices/" + deviceId + "/myTournaments/" + tourneyId).set(true);
  } catch (_e) {}
}

function isMyTournament(tourneyId) {
  if (isMasterAdminMode()) return true;
  const list = getMyTournamentIds();
  return list.includes(tourneyId);
}

function isMasterAdminMode() {
  try {
    return localStorage.getItem("cricket_master_admin_mode") === "true";
  } catch (_e) {
    return false;
  }
}

function toggleMasterAdminMode() {
  const current = isMasterAdminMode();
  try {
    localStorage.setItem("cricket_master_admin_mode", (!current).toString());
  } catch (_e) {}
  const btn = document.getElementById("masterModeBtn");
  if (!current) {
    state.currentUser.role = "ADMIN_AUCTIONEER";
    if (btn) { btn.innerText = "👑 Master ON"; btn.style.borderColor = "var(--color-gold)"; }
    attachMasterModeWeb();
  } else {
    if (btn) { btn.innerText = "👑 Master"; btn.style.borderColor = ""; }
    detachMasterModeWeb();
  }
  renderAll();
  showToast(!current ? "🔓 MASTER ADMIN UNLOCKED: All tournaments visible with full CRUD control!" : "🔒 Master Admin Mode Disabled: Restored device view");
}

function registerBrowserDevice() {
  const deviceId = getBrowserDeviceId();
  const dateFormat = new Date().toISOString();
  const deviceInfo = {
    deviceId: deviceId,
    platform: "Web Browser",
    userAgent: navigator.userAgent,
    language: navigator.language || "en",
    screenWidth: window.screen ? window.screen.width : 0,
    screenHeight: window.screen ? window.screen.height : 0,
    lastSeenDate: dateFormat,
    lastSeenTimestamp: Date.now()
  };
  try {
    db.ref("v2/devices/" + deviceId + "/device_info").set(deviceInfo);
  } catch (e) {
    console.error("Device registration error:", e);
  }
}

function loadLocalCacheFirst() {
  try {
    const cached = localStorage.getItem("cricket_local_schema");
    if (cached) {
      applySchemaData(cached);
    }
  } catch (e) {
    console.error("Local cache load error:", e);
  }
}

function setupOfflineSyncListeners() {
  window.addEventListener("online", () => {
    showToast("Internet restored! Syncing data with cloud...");
    saveToFirebase();
  });

  window.addEventListener("offline", () => {
    showToast("Internet offline: actions saved locally & will sync when online.");
  });
}

// --- INITIALIZATION & REALTIME DB LISTENERS ---
document.addEventListener("DOMContentLoaded", () => {
  initWebTheme();
  setupNavigation();
  setupRoleSelector();
  registerBrowserDevice();
  loadLocalCacheFirst();
  listenToFirebase();
  startBidTimer();
  setupOfflineSyncListeners();
});

function ensureArray(val) {
  if (!val) return [];
  if (Array.isArray(val)) return val;
  if (typeof val === 'object') return Object.values(val);
  return [];
}

function applySchemaData(data) {
  if (!data) return false;
  let parsed = data;
  if (typeof data === 'string') {
    try {
      parsed = JSON.parse(data);
    } catch (e) {
      return false;
    }
  }
  if (parsed && typeof parsed === 'object') {
    state.tournaments = ensureArray(parsed.tournaments);
    state.teams = ensureArray(parsed.teams);
    state.players = ensureArray(parsed.players);
    state.bids = ensureArray(parsed.bids);
    state.matches = ensureArray(parsed.matches);
    state.ballRecords = ensureArray(parsed.ballRecords);
    state.auctionState = parsed.auctionState || {};
    state.activeTournamentId = parsed.activeTournamentId || (state.tournaments[0] ? state.tournaments[0].id : null);
    state.activePlayerId = parsed.activePlayerId || (state.players[0] ? state.players[0].id : null);
    state.activeMatchId = parsed.activeMatchId || (state.matches[0] ? state.matches[0].id : null);

    renderAll();
    return true;
  }
  return false;
}

// --- REALTIME LISTENER FOR VERTICAL FIREBASE STRUCTURE ---
let masterTourneysRef = null;
const singleTourneyListeners = {};
const firebaseTourneyCache = {};

function listenToFirebase() {
  if (!db) return;
  try {
    const deviceId = getBrowserDeviceId();
    registerBrowserDevice();

    // Listen only to this device's claimed/joined tournaments
    db.ref("v2/devices/" + deviceId + "/myTournaments").on("value", (snap) => {
      const data = snap.val() || {};
      const currentIds = Object.keys(data);
      currentIds.forEach(tId => {
        listenToSingleTournament(tId);
      });
    });

    if (isMasterAdminMode()) {
      attachMasterModeWeb();
    }
  } catch (err) {
    console.warn("listenToFirebase notice:", err);
  }
}

function listenToSingleTournament(tId) {
  if (!db || !tId || singleTourneyListeners[tId]) return;
  singleTourneyListeners[tId] = true;
  db.ref("v2/tournaments/" + tId).on("value", (snap) => {
    const tData = snap.val();
    if (tData) {
      firebaseTourneyCache[tId] = tData;
    } else {
      delete firebaseTourneyCache[tId];
    }
    applyStructuredFirebaseData(firebaseTourneyCache);
  });
}

function attachMasterModeWeb() {
  if (!db || masterTourneysRef) return;
  masterTourneysRef = db.ref("v2/tournaments");
  masterTourneysRef.on("value", (snapshot) => {
    const data = snapshot.val();
    if (data && typeof data === 'object') {
      Object.keys(firebaseTourneyCache).forEach(k => delete firebaseTourneyCache[k]);
      Object.assign(firebaseTourneyCache, data);
      applyStructuredFirebaseData(firebaseTourneyCache);
    }
  });
}

function detachMasterModeWeb() {
  if (masterTourneysRef) {
    masterTourneysRef.off();
    masterTourneysRef = null;
  }
  renderAll();
}

function cleanLegacyFirebaseNodes() {
  // Legacy nodes are removed; keep no-op for backward compatibility
}

function applyStructuredFirebaseData(data) {
  if (!data || typeof data !== 'object') return;

  const tourneysList = [];
  const teamsList = [];
  const playersList = [];
  const matchesList = [];
  const ballsList = [];
  const bidsList = [];
  const auctionStateMap = {};

  const myTourneyIds = getMyTournamentIds();

  Object.keys(data).forEach(tId => {
    if (tId === "t1" || tId === "tournament_1" || tId.startsWith("demo_")) return;
    const tObj = data[tId];
    if (!tObj) return;

    // Tournament Info
    const info = tObj.info || tObj;
    if (info.name === "IPL 2026 Mega Auction") return;
    tourneysList.push({
      id: tId,
      name: info.name || "Tournament",
      adminCode: info.adminCode || "ADM2026",
      scorerInviteCode: info.scorerInviteCode || "SC8K2M",
      spectatorInviteCode: info.spectatorInviteCode || ("SPEC" + tId.slice(-4).toUpperCase()),
      defaultPurse: parseFloat(info.defaultPurse) || 100.0,
      maxSlots: parseInt(info.maxSlots) || 25,
      maxOverseas: parseInt(info.maxOverseas) || 8,
      createdAt: info.createdAt || Date.now(),
      creatorDeviceId: info.creatorDeviceId || ""
    });

    // Teams
    if (tObj.teams && typeof tObj.teams === 'object') {
      Object.values(tObj.teams).forEach(tm => {
        if (tm && tm.id) {
          teamsList.push({
            id: tm.id,
            tournamentId: tm.tournamentId || tId,
            name: tm.name || "Team",
            shortCode: tm.shortCode || "TM",
            primaryColorHex: tm.primaryColorHex || "#FFD700",
            totalPurse: parseFloat(tm.totalPurse) || 100.0,
            spentPurse: parseFloat(tm.spentPurse) || 0.0,
            inviteCode: tm.inviteCode || "",
            captainEmail: tm.captainEmail || ""
          });
        }
      });
    }

    // Players
    if (tObj.players && typeof tObj.players === 'object') {
      Object.values(tObj.players).forEach(p => {
        if (p && p.id) {
          playersList.push({
            id: p.id,
            tournamentId: p.tournamentId || tId,
            name: p.name || "Player",
            role: p.role || "BATSMAN",
            country: p.country || "India",
            isOverseas: !!p.isOverseas,
            basePrice: parseFloat(p.basePrice) || 2.0,
            currentBid: parseFloat(p.currentBid) || parseFloat(p.basePrice) || 2.0,
            highestBidderTeamId: p.highestBidderTeamId || null,
            status: p.status || "UP_NEXT",
            soldToTeamId: p.soldToTeamId || null,
            soldPrice: p.soldPrice ? parseFloat(p.soldPrice) : null,
            imageUrl: p.imageUrl || "",
            stats: p.stats || "",
            setName: p.setName || "Set 1",
            isFixedSet: !!p.isFixedSet
          });
        }
      });
    }

    // Matches
    if (tObj.matches && typeof tObj.matches === 'object') {
      Object.values(tObj.matches).forEach(m => {
        if (m && m.id) {
          matchesList.push({
            id: m.id,
            tournamentId: m.tournamentId || tId,
            teamAId: m.teamAId || "",
            teamBId: m.teamBId || "",
            totalOvers: parseInt(m.totalOvers) || 20,
            teamARuns: parseInt(m.teamARuns) || 0,
            teamAWickets: parseInt(m.teamAWickets) || 0,
            teamAOversBatted: parseFloat(m.teamAOversBatted) || 0.0,
            teamBRuns: parseInt(m.teamBRuns) || 0,
            teamBWickets: parseInt(m.teamBWickets) || 0,
            teamBOversBatted: parseFloat(m.teamBOversBatted) || 0.0,
            currentInnings: parseInt(m.currentInnings) || 1,
            status: m.status || "UPCOMING",
            winnerTeamId: m.winnerTeamId || null,
            resultSummary: m.resultSummary || ""
          });
        }
      });
    }

    // Ball Records
    if (tObj.ballRecords && typeof tObj.ballRecords === 'object') {
      Object.values(tObj.ballRecords).forEach(b => {
        if (b && b.id) ballsList.push(b);
      });
    }

    // Bids
    if (tObj.bids && typeof tObj.bids === 'object') {
      Object.values(tObj.bids).forEach(b => {
        if (b && b.id) bidsList.push(b);
      });
    }

    // Auction State
    if (tObj.auctionState && typeof tObj.auctionState === 'object') {
      auctionStateMap[tId] = {
        isBiddingStarted: !!tObj.auctionState.isBiddingStarted,
        readyCaptains: tObj.auctionState.readyCaptains || {}
      };
    }
  });

  state.tournaments = tourneysList;
  state.teams = teamsList;
  state.players = playersList;
  state.matches = matchesList;
  state.ballRecords = ballsList;
  state.bids = bidsList;
  state.auctionState = auctionStateMap;

  // Active tournament selection scoped to my tournaments
  const myTourneys = tourneysList.filter(t => myTourneyIds.includes(t.id));
  if (myTourneys.length > 0) {
    if (!myTourneys.some(t => t.id === state.activeTournamentId)) {
      state.activeTournamentId = myTourneys[0].id;
    }
  } else if (tourneysList.length > 0 && !tourneysList.some(t => t.id === state.activeTournamentId)) {
    state.activeTournamentId = tourneysList[0].id;
  }

  // Active player selection
  const currentTourneyPlayers = state.players.filter(p => p.tournamentId === state.activeTournamentId);
  if (!currentTourneyPlayers.some(p => p.id === state.activePlayerId)) {
    state.activePlayerId = currentTourneyPlayers[0] ? currentTourneyPlayers[0].id : null;
  }

  // Active match selection
  const currentTourneyMatches = state.matches.filter(m => m.tournamentId === state.activeTournamentId);
  if (!currentTourneyMatches.some(m => m.id === state.activeMatchId)) {
    state.activeMatchId = currentTourneyMatches[0] ? currentTourneyMatches[0].id : null;
  }

  // Save to local cache
  try {
    localStorage.setItem("cricket_local_schema", JSON.stringify(state));
  } catch (_e) {}

  renderAll();
}

// --- SYNC TO FIREBASE (VERTICAL SUB-NODES, NO HORIZONTAL SCROLL) ---
function saveToFirebase() {
  // 1. Durability in localStorage first
  try {
    localStorage.setItem("cricket_local_schema", JSON.stringify(state));
  } catch (_e) {}

  if (!db) return;

  // 2. Clean legacy nodes
  cleanLegacyFirebaseNodes();

  const deviceId = getBrowserDeviceId();

  try {
    // 3. Vertical tournament objects
    state.tournaments.forEach(tourney => {
      if (tourney.isOfflineOnly || (tourney.id && tourney.id.startsWith("demo_")) || tourney.id === "t1" || tourney.id === "tournament_1" || tourney.name === "IPL 2026 Mega Auction") return;
      const tRef = db.ref("v2/tournaments/" + tourney.id);

    // Info node
    tRef.child("info").set({
      id: tourney.id,
      name: tourney.name,
      adminCode: tourney.adminCode || "ADM2026",
      scorerInviteCode: tourney.scorerInviteCode || "SC8K2M",
      spectatorInviteCode: tourney.spectatorInviteCode || ("SPEC" + tourney.id.slice(-4).toUpperCase()),
      defaultPurse: tourney.defaultPurse || 100.0,
      maxSlots: tourney.maxSlots || 25,
      maxOverseas: tourney.maxOverseas || 8,
      createdAt: tourney.createdAt || Date.now(),
      creatorDeviceId: tourney.creatorDeviceId || deviceId
    });

    // Teams node
    const tourneyTeams = state.teams.filter(t => t.tournamentId === tourney.id);
    if (tourneyTeams.length > 0) {
      const teamsObj = {};
      tourneyTeams.forEach(t => {
        teamsObj[t.id] = {
          id: t.id,
          tournamentId: t.tournamentId,
          name: t.name,
          shortCode: t.shortCode,
          primaryColorHex: t.primaryColorHex || "#FFD700",
          totalPurse: t.totalPurse || 100.0,
          spentPurse: t.spentPurse || 0.0,
          inviteCode: t.inviteCode || "",
          captainEmail: t.captainEmail || ""
        };
      });
      tRef.child("teams").set(teamsObj);
    } else {
      tRef.child("teams").remove();
    }

    // Players node
    const tourneyPlayers = state.players.filter(p => p.tournamentId === tourney.id);
    if (tourneyPlayers.length > 0) {
      const playersObj = {};
      tourneyPlayers.forEach(p => {
        playersObj[p.id] = {
          id: p.id,
          tournamentId: p.tournamentId,
          name: p.name,
          role: p.role || "BATSMAN",
          country: p.country || "India",
          isOverseas: !!p.isOverseas,
          basePrice: p.basePrice || 2.0,
          currentBid: p.currentBid || p.basePrice || 2.0,
          highestBidderTeamId: p.highestBidderTeamId || "",
          status: p.status || "UP_NEXT",
          soldToTeamId: p.soldToTeamId || "",
          soldPrice: p.soldPrice || 0.0,
          imageUrl: p.imageUrl || "",
          stats: p.stats || "",
          setName: p.setName || "Set 1",
          isFixedSet: !!p.isFixedSet
        };
      });
      tRef.child("players").set(playersObj);
    } else {
      tRef.child("players").remove();
    }

    // Matches node
    const tourneyMatches = state.matches.filter(m => m.tournamentId === tourney.id);
    if (tourneyMatches.length > 0) {
      const matchesObj = {};
      tourneyMatches.forEach(m => {
        matchesObj[m.id] = {
          id: m.id,
          tournamentId: m.tournamentId,
          teamAId: m.teamAId || "",
          teamBId: m.teamBId || "",
          totalOvers: m.totalOvers || 20,
          teamARuns: m.teamARuns || 0,
          teamAWickets: m.teamAWickets || 0,
          teamAOversBatted: m.teamAOversBatted || 0.0,
          teamBRuns: m.teamBRuns || 0,
          teamBWickets: m.teamBWickets || 0,
          teamBOversBatted: m.teamBOversBatted || 0.0,
          currentInnings: m.currentInnings || 1,
          status: m.status || "UPCOMING",
          winnerTeamId: m.winnerTeamId || "",
          resultSummary: m.resultSummary || ""
        };
      });
      tRef.child("matches").set(matchesObj);
    } else {
      tRef.child("matches").remove();
    }

    // BallRecords node
    const tourneyBalls = state.ballRecords.filter(b => b.tournamentId === tourney.id);
    if (tourneyBalls.length > 0) {
      const ballsObj = {};
      tourneyBalls.forEach(b => {
        ballsObj[b.id] = {
          id: b.id,
          matchId: b.matchId || "",
          tournamentId: b.tournamentId || tourney.id,
          innings: b.innings || 1,
          overNumber: b.overNumber || 0,
          ballInOver: b.ballInOver || 1,
          runsScored: b.runsScored || 0,
          extraRuns: b.extraRuns || 0,
          extraType: b.extraType || "NONE",
          isWicket: !!b.isWicket,
          batsmanName: b.batsmanName || "",
          bowlerName: b.bowlerName || "",
          timestamp: b.timestamp || Date.now()
        };
      });
      tRef.child("ballRecords").set(ballsObj);
    } else {
      tRef.child("ballRecords").remove();
    }

    // Bids node
    const tourneyBids = state.bids.filter(b => b.tournamentId === tourney.id);
    if (tourneyBids.length > 0) {
      const bidsObj = {};
      tourneyBids.forEach(b => {
        bidsObj[b.id] = {
          id: b.id,
          playerId: b.playerId || "",
          teamId: b.teamId || "",
          amount: b.amount || 0.0,
          timestamp: b.timestamp || Date.now(),
          tournamentId: b.tournamentId || tourney.id
        };
      });
      tRef.child("bids").set(bidsObj);
    } else {
      tRef.child("bids").remove();
    }
  });
  } catch (err) {
    console.warn("saveToFirebase vertical tournament sync warning:", err);
  }

  // Device heartbeat
  try {
    db.ref("v2/devices/" + deviceId + "/lastSeenTimestamp").set(Date.now());
  } catch (_e) {}
}

// --- AUCTION READINESS ENGINE ---
function getActiveAuctionState() {
  const tId = state.activeTournamentId;
  if (!tId) return { isBiddingStarted: false, readyCaptains: {} };
  if (!state.auctionState) state.auctionState = {};
  if (!state.auctionState[tId]) {
    state.auctionState[tId] = { isBiddingStarted: false, readyCaptains: {} };
  }
  return state.auctionState[tId];
}

function getJoinedCaptainTeams() {
  const auctionState = getActiveAuctionState();
  const readyKeys = Object.keys(auctionState.readyCaptains || {});
  const activeTeams = state.teams.filter(t => t.tournamentId === state.activeTournamentId);
  const joinedTeamIds = new Set(readyKeys);
  if (state.currentUser.role === "TEAM_CAPTAIN" && state.currentUser.assignedTeamId) {
    joinedTeamIds.add(state.currentUser.assignedTeamId);
  }
  return activeTeams.filter(t => joinedTeamIds.has(t.id));
}

function areAllCaptainsReady() {
  const joinedTeams = getJoinedCaptainTeams();
  if (joinedTeams.length === 0) return true; // Solo admin mode
  const auctionState = getActiveAuctionState();
  const readyMap = auctionState.readyCaptains || {};
  return joinedTeams.every(t => readyMap[t.id] === true);
}

function toggleCaptainReady() {
  if (state.currentUser.role !== "TEAM_CAPTAIN" || !state.currentUser.assignedTeamId) {
    showToast("Please claim or switch to your Captain role first!");
    return;
  }
  const myTeamId = state.currentUser.assignedTeamId;
  const auctionState = getActiveAuctionState();
  const currentReady = !!(auctionState.readyCaptains && auctionState.readyCaptains[myTeamId]);
  const newReady = !currentReady;

  if (!auctionState.readyCaptains) auctionState.readyCaptains = {};
  auctionState.readyCaptains[myTeamId] = newReady;

  const tId = state.activeTournamentId;
  if (tId) {
    db.ref("v2/tournaments/" + tId + "/auctionState/readyCaptains/" + myTeamId).set(newReady);
  }
  renderAuctionArena();
  showToast(newReady ? "✅ You are marked as READY!" : "⏳ Marked as NOT READY");
}

function startAuctionBidding(force = false) {
  if (state.currentUser.role !== "ADMIN_AUCTIONEER") {
    showToast("Only Admin can start the auction bidding!");
    return;
  }
  if (!force && !areAllCaptainsReady()) {
    showToast("Cannot start bidding: Not all captains are ready!");
    return;
  }
  const tId = state.activeTournamentId;
  if (!tId) return;
  const auctionState = getActiveAuctionState();
  auctionState.isBiddingStarted = true;
  db.ref("v2/tournaments/" + tId + "/auctionState/isBiddingStarted").set(true);
  renderAuctionArena();
  showToast("🚀 Auction Bidding has STARTED! Bids are now open!");
}

function resetAuctionBidding() {
  const tId = state.activeTournamentId;
  if (!tId) return;
  const auctionState = getActiveAuctionState();
  auctionState.isBiddingStarted = false;
  auctionState.readyCaptains = {};
  db.ref("v2/tournaments/" + tId + "/auctionState").set({
    isBiddingStarted: false,
    readyCaptains: {}
  });
  renderAuctionArena();
  showToast("🔄 Auction readiness reset for next round");
}

// --- RENDER ROUTINER ---
function renderAll() {
  renderHeaderRole();
  renderTournaments();
  renderAuctionArena();
  renderTeams();
  renderPlayers();
  renderLiveScorer();
  renderPointsTable();
  renderMvpLeaderboard();
}

// --- NAVIGATION TABS ---
function setupNavigation() {
  const switchTab = (target) => {
    document.querySelectorAll(".nav-btn, .mobile-nav-btn").forEach(b => {
      b.classList.toggle("active", b.getAttribute("data-tab") === target);
    });
    document.querySelectorAll(".tab-pane").forEach(pane => pane.classList.remove("active"));
    const targetPane = document.getElementById(target);
    if (targetPane) targetPane.classList.add("active");
  };

  document.querySelectorAll(".nav-btn, .mobile-nav-btn").forEach(btn => {
    btn.addEventListener("click", () => {
      const target = btn.getAttribute("data-tab");
      if (target) switchTab(target);
    });
  });

  const masterBtn = document.getElementById("masterModeBtn");
  if (masterBtn && isMasterAdminMode()) {
    masterBtn.innerText = "👑 Master ON";
    masterBtn.style.borderColor = "var(--color-gold)";
  }

  const subButtons = document.querySelectorAll(".sub-nav-btn");
  subButtons.forEach(btn => {
    btn.addEventListener("click", () => {
      subButtons.forEach(b => b.classList.remove("active"));
      btn.classList.add("active");
      const target = btn.getAttribute("data-subtab");
      document.querySelectorAll(".sub-tab-pane").forEach(pane => pane.classList.remove("active"));
      const targetSubPane = document.getElementById(target);
      if (targetSubPane) targetSubPane.classList.add("active");
    });
  });
}

function setupRoleSelector() {
  const select = document.getElementById("userRoleSelect");
  select.addEventListener("change", (e) => {
    state.currentUser.role = e.target.value;
    state.currentUser.assignedTeamId = null;
    renderAll();
    showToast("Role switched to: " + e.target.options[e.target.selectedIndex].text);
  });
}

function renderHeaderRole() {
  const badge = document.getElementById("currentRoleBadge");
  const role = state.currentUser.role;
  let text = "👑 Admin Auctioneer";
  if (role === "TEAM_CAPTAIN") {
    const team = state.teams.find(t => t.id === state.currentUser.assignedTeamId);
    text = team ? `🛡️ Captain (${team.shortCode})` : "🛡️ Team Captain";
  } else if (role === "SCORER") {
    text = "📊 Live Scorer";
  } else if (role === "SPECTATOR") {
    text = "👀 Spectator";
  }
  badge.innerHTML = `<span>${text}</span>`;
}

function renderAuctionReadinessCard() {
  const card = document.getElementById("auctionReadinessCard");
  if (!card) return;

  const auctionState = getActiveAuctionState();
  const isStarted = !!auctionState.isBiddingStarted;
  const joinedTeams = getJoinedCaptainTeams();
  const isSolo = joinedTeams.length === 0;
  const allReady = areAllCaptainsReady();
  const role = state.currentUser.role;

  if (isStarted) {
    card.innerHTML = `
      <div class="card" style="margin-bottom: 0; background: linear-gradient(135deg, rgba(0,230,118,0.1) 0%, rgba(0,210,255,0.05) 100%); border-color: var(--color-green); display: flex; justify-content: space-between; align-items: center; padding: 12px 18px;">
        <div style="display: flex; align-items: center; gap: 10px;">
          <span style="font-size: 1.3rem;">🚀</span>
          <div>
            <div style="font-weight: 800; color: var(--color-green); font-size: 0.95rem;">BIDDING ACTIVE &amp; LIVE</div>
            <div style="font-size: 0.75rem; color: var(--color-text-sub);">Captains are connected and live bids are being accepted.</div>
          </div>
        </div>
        ${role === "ADMIN_AUCTIONEER" ? `
          <button class="btn btn-sm btn-secondary" onclick="resetAuctionBidding()" style="font-size: 0.75rem;">Reset Ready Check</button>
        ` : ''}
      </div>
    `;
    return;
  }

  // Not started yet
  if (role === "TEAM_CAPTAIN") {
    const myTeam = state.teams.find(t => t.id === state.currentUser.assignedTeamId);
    const myReady = !!(myTeam && auctionState.readyCaptains && auctionState.readyCaptains[myTeam.id]);
    card.innerHTML = `
      <div class="card" style="margin-bottom: 0; background: rgba(0,210,255,0.06); border-color: ${myReady ? 'var(--color-green)' : 'var(--color-gold)'}; padding: 16px;">
        <div style="display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 12px;">
          <div>
            <div style="font-size: 0.75rem; font-weight: 800; color: var(--color-gold); letter-spacing: 1px;">🛡️ CAPTAIN READINESS CHECK</div>
            <h4 style="color: var(--color-text-main); margin-top: 2px;">
              Team: <strong>${myTeam ? myTeam.name : 'Unknown Team'}</strong> &mdash; 
              Status: <span style="color: ${myReady ? 'var(--color-green)' : 'var(--color-red)'}; font-weight: 800;">${myReady ? '✅ READY' : '⏳ NOT READY'}</span>
            </h4>
            <p style="color: var(--color-text-sub); font-size: 0.8rem; margin-top: 4px;">
              ${myReady ? 'You are ready! Waiting for Admin to start bidding.' : 'Click the button below when your team is ready to begin bidding.'}
            </p>
          </div>
          <button class="btn ${myReady ? 'btn-secondary' : 'btn-success'}" onclick="toggleCaptainReady()" style="padding: 10px 20px; font-weight: 800;">
            ${myReady ? 'READY ✅ (Click to change)' : 'I AM READY 👍'}
          </button>
        </div>
      </div>
    `;
  } else if (role === "ADMIN_AUCTIONEER") {
    if (isSolo) {
      card.innerHTML = `
        <div class="card" style="margin-bottom: 0; background: rgba(255,215,0,0.05); border-color: rgba(255,215,0,0.3); padding: 12px 18px; display: flex; justify-content: space-between; align-items: center;">
          <div style="display: flex; align-items: center; gap: 10px;">
            <span style="font-size: 1.2rem;">👤</span>
            <div>
              <div style="font-weight: 800; color: var(--color-gold); font-size: 0.9rem;">SOLO ADMIN MODE ACTIVE</div>
              <div style="font-size: 0.75rem; color: var(--color-text-sub);">No captains joined via invite codes yet. Direct bidding is enabled!</div>
            </div>
          </div>
          <span class="chip" style="background: rgba(0,230,118,0.15); color: var(--color-green); font-size: 0.75rem;">Open Bidding</span>
        </div>
      `;
    } else {
      const readyPills = joinedTeams.map(t => {
        const isR = !!(auctionState.readyCaptains && auctionState.readyCaptains[t.id]);
        return `<span class="chip" style="background: ${isR ? 'rgba(0,230,118,0.2)' : 'rgba(255,23,68,0.2)'}; color: ${isR ? 'var(--color-green)' : 'var(--color-red)'}; font-size: 0.75rem; font-weight: 800;">${t.shortCode}: ${isR ? '✅ Ready' : '⏳ Waiting'}</span>`;
      }).join(" ");

      card.innerHTML = `
        <div class="card" style="margin-bottom: 0; background: rgba(0,210,255,0.06); border-color: var(--color-blue); padding: 16px;">
          <div style="display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 12px;">
            <div>
              <div style="font-size: 0.75rem; font-weight: 800; color: var(--color-blue); letter-spacing: 1px;">👑 AUCTION READINESS MONITOR</div>
              <div style="margin-top: 6px; display: flex; gap: 6px; flex-wrap: wrap;">${readyPills}</div>
              <p style="color: var(--color-text-sub); font-size: 0.8rem; margin-top: 6px;">
                ${allReady ? '🎉 All joined captains are READY! You can now start the auction.' : 'Waiting for all joined captains to mark themselves Ready.'}
              </p>
            </div>
            <div style="display: flex; gap: 8px;">
              <button class="btn btn-gold" onclick="startAuctionBidding(false)" ${allReady ? '' : 'disabled style="opacity: 0.5; cursor: not-allowed;"'}>
                START BIDDING 🚀
              </button>
              ${!allReady ? `<button class="btn btn-sm btn-secondary" onclick="startAuctionBidding(true)" title="Force start without waiting">Override ⚠️</button>` : ''}
            </div>
          </div>
        </div>
      `;
    }
  } else {
    // Scorer / Spectator
    card.innerHTML = `
      <div class="card" style="margin-bottom: 0; background: rgba(255,255,255,0.03); border-color: var(--color-border); padding: 10px 16px;">
        <span style="font-size: 0.8rem; color: var(--color-text-sub);">⏳ Waiting for captains &amp; admin to start bidding...</span>
      </div>
    `;
  }
}

// --- AUCTION ARENA ENGINE ---
function renderAuctionArena() {
  renderAuctionReadinessCard();

  const activeTourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
  const aucStreamEl = document.getElementById("auctionLiveStreamContainer");
  if (aucStreamEl) {
    const aUrl = activeTourney?.auctionLiveStreamUrl || "";
    if (aUrl) {
      const vidId = extractYouTubeVideoId(aUrl);
      aucStreamEl.style.display = "block";
      aucStreamEl.innerHTML = `
        <div style="background: var(--bg-card); border: 1px solid rgba(255,0,0,0.4); border-radius: 12px; padding: 10px;">
          <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px;">
            <strong style="color: #FFF; font-size: 0.85rem;">🔴 AUCTION YOUTUBE LIVE</strong>
            <button class="btn btn-sm btn-secondary" onclick="window.open('${vidId ? 'https://www.youtube.com/watch?v=' + vidId : aUrl}', '_blank')">Watch on YouTube ↗</button>
          </div>
          ${vidId ? `<div style="position: relative; padding-bottom: 56.25%; height: 0; overflow: hidden; border-radius: 8px;"><iframe style="position: absolute; top:0; left: 0; width: 100%; height: 100%; border: 0;" src="https://www.youtube-nocookie.com/embed/${vidId}?autoplay=1&playsinline=1" allowfullscreen></iframe></div>` : `<a href="${aUrl}" target="_blank" style="color: var(--color-gold); font-size: 0.8rem;">${aUrl}</a>`}
        </div>`;
    } else {
      aucStreamEl.style.display = "none";
    }
  }

  const player = state.players.find(p => p.id === state.activePlayerId);
  if (!player) {
    const nameEl = document.getElementById("stagePlayerName");
    if (nameEl) nameEl.innerText = "No Player Staged";
    const bidEl = document.getElementById("stageCurrentBid");
    if (bidEl) bidEl.innerText = "₹0.00 Cr";
    return;
  }

  document.getElementById("stagePlayerName").innerText = player.name;
  document.getElementById("stageSetTag").innerText = player.setName || "Set 1";
  document.getElementById("stageCountryTag").innerText = player.isOverseas ? `Overseas (${player.country})` : player.country;
  document.getElementById("stageRoleTag").innerText = player.role;
  document.getElementById("stageBasePriceTag").innerText = `Base: ₹${player.basePrice.toFixed(2)} Cr`;
  document.getElementById("stageStatsText").innerText = player.stats || "No career stats recorded";
  document.getElementById("stagePlayerImg").src = getDirectDriveUrl(player.imageUrl);

  const fixedChip = document.getElementById("stageFixedSetChip");
  fixedChip.innerText = player.isFixedSet ? "⭐ Fixed Set" : "+ Fix Set";
  fixedChip.style.backgroundColor = player.isFixedSet ? "var(--color-gold)" : "var(--bg-surface)";
  fixedChip.style.color = player.isFixedSet ? "#000" : "var(--color-text-main)";

  const currentBidEl = document.getElementById("stageCurrentBid");
  currentBidEl.innerText = `₹${(player.currentBid || player.basePrice).toFixed(2)} Cr`;
  currentBidEl.style.color = player.status === "SOLD" ? "var(--color-green)" : "var(--color-gold)";

  const bidderBadge = document.getElementById("stageHighestBidderBadge");
  const highestTeam = state.teams.find(t => t.id === player.highestBidderTeamId);
  if (highestTeam) {
    bidderBadge.style.display = "inline-flex";
    document.getElementById("bidderAvatar").innerText = highestTeam.shortCode;
    document.getElementById("bidderAvatar").style.backgroundColor = highestTeam.primaryColorHex || "var(--color-gold)";
    document.getElementById("bidderTeamName").innerText = highestTeam.name;
    document.getElementById("bidderTeamPurse").innerText = `Purse: ₹${(highestTeam.totalPurse - highestTeam.spentPurse).toFixed(2)} Cr`;
  } else {
    bidderBadge.style.display = "none";
  }

  // Bidding Team Lock Indicator
  const lockLabel = document.getElementById("biddingTeamLockedLabel");
  if (state.currentUser.role === "TEAM_CAPTAIN" && state.currentUser.assignedTeamId) {
    const assignedTeam = state.teams.find(t => t.id === state.currentUser.assignedTeamId);
    lockLabel.innerText = `🔒 ${assignedTeam ? assignedTeam.name : "My Team"}`;
  } else {
    lockLabel.innerText = "⚡ Open Bidding";
  }

  // Admin Controls Visibility
  const adminControls = document.getElementById("adminAuctioneerControls");
  adminControls.style.display = state.currentUser.role === "ADMIN_AUCTIONEER" ? "flex" : "none";

  renderBidsLog(player.id);
  renderRecentlySold();
}

function renderRecentlySold() {
  const container = document.getElementById("recentlySoldContainer");
  const badge = document.getElementById("recentlySoldBadge");
  if (!container) return;

  const soldPlayers = state.players.filter(p => p.status === "SOLD" && (!state.activeTournamentId || p.tournamentId === state.activeTournamentId));
  const last3 = soldPlayers.slice(-3).reverse();
  if (badge) badge.innerText = last3.length;

  if (last3.length === 0) {
    container.innerHTML = `<p style="color: var(--color-text-sub); font-size: 0.85rem;">No players sold yet in this tournament</p>`;
    return;
  }

  const isAdmin = state.currentUser.role === "ADMIN_AUCTIONEER";
  container.innerHTML = last3.map(p => {
    const buyer = state.teams.find(t => t.id === p.soldToTeamId);
    return `
      <div style="display: flex; justify-content: space-between; align-items: center; background: var(--bg-surface); padding: 8px 12px; border-radius: 8px;">
        <div style="display: flex; align-items: center; gap: 8px;">
          <span style="font-weight: 700;">${p.name}</span>
          <span style="font-size: 0.75rem; color: var(--color-text-sub);">${p.role || ''}</span>
          ${buyer ? `<span style="font-size: 0.75rem; color: var(--color-gold); font-weight: bold;">• ${buyer.shortCode}</span>` : ''}
        </div>
        <div style="display: flex; align-items: center; gap: 8px;">
          <span style="color: var(--color-green); font-weight: 900;">₹${(p.soldPrice || p.currentBid).toFixed(2)} Cr</span>
          ${isAdmin ? `<button class="btn btn-sm btn-danger" onclick="removePlayerFromTeamForReAuction('${p.id}')" style="font-size: 0.7rem; padding: 2px 6px;">UNDO</button>` : ''}
        </div>
      </div>
    `;
  }).join("");
}

function renderBidsLog(playerId) {
  const container = document.getElementById("bidsLogContainer");
  const playerBids = state.bids.filter(b => b.playerId === playerId).reverse();
  if (playerBids.length === 0) {
    container.innerHTML = `<p style="color: var(--color-text-sub); font-size: 0.85rem;">No bids placed for this player yet</p>`;
    return;
  }
  container.innerHTML = playerBids.map(b => `
    <div style="display: flex; justify-content: space-between; background: var(--bg-surface); padding: 8px 12px; border-radius: 8px;">
      <span style="font-weight: 700;">${b.teamName}</span>
      <span style="color: var(--color-gold); font-weight: 900;">₹${b.amount.toFixed(2)} Cr</span>
    </div>
  `).join("");
}

function placeBid(increment) {
  const auctionState = getActiveAuctionState();
  const joinedTeams = getJoinedCaptainTeams();

  // If captains have joined and auction bidding is not started, block bidding
  if (!auctionState.isBiddingStarted && joinedTeams.length > 0) {
    showToast("⚠️ Bidding is locked! All captains must click READY and Admin must start the bidding.");
    return;
  }

  const player = state.players.find(p => p.id === state.activePlayerId);
  if (!player || player.status === "SOLD") return;

  let teamId = null;
  if (state.currentUser.role === "TEAM_CAPTAIN" && state.currentUser.assignedTeamId) {
    teamId = state.currentUser.assignedTeamId;
  } else if (state.teams.length > 0) {
    teamId = state.teams[0].id;
  }
  if (!teamId) { showToast("No team available to bid"); return; }

  const team = state.teams.find(t => t.id === teamId);
  const newBidVal = (player.currentBid || player.basePrice) + increment;
  if ((team.totalPurse - team.spentPurse) < newBidVal) {
    showToast("Insufficient purse budget!");
    return;
  }

  player.currentBid = newBidVal;
  player.highestBidderTeamId = team.id;
  player.status = "BIDDING";

  state.bids.push({
    id: "b_" + Date.now(),
    playerId: player.id,
    teamId: team.id,
    teamName: team.name,
    amount: newBidVal,
    timestamp: Date.now(),
    tournamentId: player.tournamentId || state.activeTournamentId
  });

  state.timerSeconds = 15;
  saveToFirebase();
  showToast(`🚀 ${team.shortCode} bid ₹${newBidVal.toFixed(2)} Cr!`);
}

function sellActivePlayer() {
  const player = state.players.find(p => p.id === state.activePlayerId);
  if (!player || !player.highestBidderTeamId) return;

  const team = state.teams.find(t => t.id === player.highestBidderTeamId);
  player.status = "SOLD";
  player.soldPrice = player.currentBid;
  player.soldToTeamId = team.id;
  team.spentPurse += player.currentBid;

  saveToFirebase();
  showToast(`🎉 ${player.name} SOLD to ${team.name} for ₹${player.currentBid.toFixed(2)} Cr!`);
}

function sellAtBasePrice() {
  const player = state.players.find(p => p.id === state.activePlayerId);
  if (!player || state.teams.length === 0) return;
  const team = state.teams[0];
  player.status = "SOLD";
  player.soldPrice = player.basePrice;
  player.soldToTeamId = team.id;
  team.spentPurse += player.basePrice;
  saveToFirebase();
  showToast(`🎉 ${player.name} SOLD at Base Price to ${team.name}!`);
}

function markUnsold() {
  const player = state.players.find(p => p.id === state.activePlayerId);
  if (!player) return;
  player.status = "UNSOLD";
  saveToFirebase();
  showToast(`❌ ${player.name} Marked UNSOLD`);
}

function editPlayerSoldPrice(playerId, newPrice) {
  const player = state.players.find(p => p.id === playerId);
  if (!player || player.status !== "SOLD" || !player.soldToTeamId) return;
  const team = state.teams.find(t => t.id === player.soldToTeamId);
  if (!team) return;
  const oldPrice = player.soldPrice || player.currentBid;
  const diff = newPrice - oldPrice;
  team.spentPurse = Math.max(0, team.spentPurse + diff);
  player.soldPrice = newPrice;
  player.currentBid = newPrice;
  saveToFirebase();
  showToast(`✏️ Sold price updated to ₹${newPrice.toFixed(2)} Cr!`);
}

function undoLastBid() {
  const player = state.players.find(p => p.id === state.activePlayerId);
  if (!player || player.status === "SOLD") return;
  const playerBids = state.bids.filter(b => b.playerId === player.id);
  if (playerBids.length === 0) return;
  const lastBid = playerBids[0];
  state.bids = state.bids.filter(b => b.id !== lastBid.id);
  const remaining = playerBids.slice(1);
  if (remaining.length > 0) {
    player.currentBid = remaining[0].amount;
    player.highestBidderTeamId = remaining[0].teamId;
    player.status = "BIDDING";
  } else {
    player.currentBid = player.basePrice;
    player.highestBidderTeamId = null;
    player.status = "UP_NEXT";
  }
  saveToFirebase();
  showToast("↩️ Last bid undone!");
}

function removePlayerFromTeamForReAuction(playerId) {
  const player = state.players.find(p => p.id === playerId);
  if (!player) return;
  const team = state.teams.find(t => t.id === player.soldToTeamId);
  if (team) {
    team.spentPurse = Math.max(0, team.spentPurse - (player.soldPrice || player.currentBid));
  }
  player.status = "UP_NEXT";
  player.soldPrice = null;
  player.soldToTeamId = null;
  player.currentBid = player.basePrice;
  player.highestBidderTeamId = null;
  state.bids = state.bids.filter(b => b.playerId !== playerId);
  state.activePlayerId = player.id;
  saveToFirebase();
  renderAll();
  showToast(`🔄 ${player.name} returned to auction pool for re-auction!`);
}

function undoLastSoldPlayer() {
  const soldPlayers = state.players.filter(p => p.status === "SOLD" && (!state.activeTournamentId || p.tournamentId === state.activeTournamentId));
  if (soldPlayers.length === 0) return;
  const lastSold = soldPlayers[soldPlayers.length - 1];
  removePlayerFromTeamForReAuction(lastSold.id);
}

function toggleFixedSet() {
  if (state.currentUser.role !== "ADMIN_AUCTIONEER") return;
  const player = state.players.find(p => p.id === state.activePlayerId);
  if (player) {
    player.isFixedSet = !player.isFixedSet;
    saveToFirebase();
  }
}

function toggleFullscreenStage() {
  const stage = document.getElementById("stageContainer");
  if (!document.fullscreenElement) {
    stage.requestFullscreen().catch(err => {
      stage.classList.toggle("fullscreen-active");
    });
  } else {
    document.exitFullscreen();
  }
}

function startBidTimer() {
  setInterval(() => {
    if (state.timerSeconds > 0) {
      state.timerSeconds--;
      const el = document.getElementById("timerVal");
      if (el) el.innerText = state.timerSeconds;
    }
  }, 1000);
}

// --- TEAMS & SQUADS ENGINE ---
function getActiveTourneyTeams() {
  return (state.teams || []).filter(t => !state.activeTournamentId || t.tournamentId === state.activeTournamentId);
}

function getActiveTourneyPlayers() {
  return (state.players || []).filter(p => !state.activeTournamentId || p.tournamentId === state.activeTournamentId);
}

function getActiveTourneyMatches() {
  return (state.matches || []).filter(m => !state.activeTournamentId || m.tournamentId === state.activeTournamentId);
}

function renderTeams() {
  const container = document.getElementById("teamsGridList");
  if (!container) return;
  const isAdmin = state.currentUser.role === "ADMIN_AUCTIONEER";
  const isMaster = isMasterAdminMode();
  const tourneyTeams = getActiveTourneyTeams();
  const tourneyPlayers = getActiveTourneyPlayers();
  container.innerHTML = tourneyTeams.map(t => {
    const remaining = t.totalPurse - t.spentPurse;
    const spentPct = Math.min(100, (t.spentPurse / t.totalPurse) * 100);
    const squad = tourneyPlayers.filter(p => p.soldToTeamId === t.id);
    return `
      <div class="team-card">
        <div class="team-header">
          <div style="display: flex; align-items: center; gap: 10px;">
            <div class="team-avatar" style="background-color: ${t.primaryColorHex || '#FFD700'}">${t.shortCode}</div>
            <div>
              <div style="font-weight: 800; color: var(--color-text-main);">${t.name}</div>
              <div class="invite-badge" onclick="copyText('${t.inviteCode}', 'Team Code')">
                <span>🔑 CODE: ${t.inviteCode}</span> 📋
              </div>
            </div>
          </div>
          <div style="display: flex; align-items: center; gap: 6px; flex-wrap: wrap;">
            <div class="chip">Purse: ₹${remaining.toFixed(2)} Cr</div>
            ${isAdmin ? `<button class="btn btn-sm" style="background: rgba(34,197,94,0.2); border: 1px solid #22c55e; color: #86efac; font-size: 0.7rem; padding: 3px 7px;" onclick="directAssignPlayerToTeamWeb('${t.id}')" title="Add Player from List without Auction">+ Player</button>` : ''}
            ${isMaster ? `<button class="btn btn-sm btn-secondary" onclick="editTeam('${t.id}')" title="Edit Team">✏️</button><button class="btn btn-sm btn-danger" onclick="deleteTeam('${t.id}')" title="Delete Team">🗑️</button>` : ''}
          </div>
        </div>
        <div class="progress-bar">
          <div class="progress-fill" style="width: ${spentPct}%;"></div>
        </div>
        <div style="margin-top: 10px; border-top: 1px solid var(--border-color); padding-top: 8px;">
          <div style="display: flex; justify-content: space-between; font-size: 0.75rem; color: var(--color-text-sub); margin-bottom: 6px;">
            <span>Squad (${squad.length})</span>
            <span>Spent: ₹${t.spentPurse.toFixed(2)} Cr</span>
          </div>
          ${squad.length === 0 ? `<p style="font-size: 0.75rem; color: var(--color-text-sub); font-style: italic;">No players acquired yet</p>` : `
            <div style="display: flex; flex-direction: column; gap: 4px; max-height: 140px; overflow-y: auto;">
              ${squad.map(p => `
                <div style="display: flex; justify-content: space-between; align-items: center; background: rgba(255,255,255,0.03); padding: 4px 8px; border-radius: 4px; font-size: 0.8rem;">
                  <span>${p.name} <small style="color: var(--color-text-sub);">(${p.role || ''})</small></span>
                  <div style="display: flex; align-items: center; gap: 6px;">
                    <span style="color: var(--color-green); font-weight: bold;">₹${(p.soldPrice || p.currentBid).toFixed(2)} Cr</span>
                    ${isAdmin ? `<button class="btn btn-sm btn-danger" onclick="removePlayerFromTeamForReAuction('${p.id}')" style="font-size: 0.65rem; padding: 1px 5px;" title="Re-Auction">🔄</button>` : ''}
                  </div>
                </div>
              `).join("")}
            </div>
          `}
        </div>
      </div>
    `;
  }).join("");
}

function directAssignPlayerToTeamWeb(teamId) {
  const team = state.teams.find(t => t.id === teamId);
  if (!team) return;
  const available = getActiveTourneyPlayers().filter(p => p.status !== "SOLD" || !p.soldToTeamId);
  if (available.length === 0) {
    showToast("⚠️ No unsold/available players in the tournament list.");
    return;
  }
  const choices = available.map((p, idx) => `${idx + 1}. ${p.name} (${p.role || 'Player'}, Base: ₹${(p.basePrice || 1).toFixed(2)} Cr)`).join("\n");
  const pickStr = prompt(`Add player directly to ${team.name}:\nEnter number (1-${available.length}):\n\n${choices}`, "1");
  if (!pickStr) return;
  const idx = parseInt(pickStr, 10) - 1;
  const player = available[idx];
  if (!player) {
    showToast("⚠️ Invalid selection.");
    return;
  }
  const defaultPrice = (player.basePrice || 1).toFixed(2);
  const priceStr = prompt(`Enter price (Cr) for ${player.name} (pre-filled with Base Price):`, defaultPrice);
  if (priceStr === null) return;
  const price = parseFloat(priceStr);
  if (isNaN(price) || price < 0) {
    showToast("⚠️ Invalid price.");
    return;
  }
  const remaining = team.totalPurse - team.spentPurse;
  if (price > remaining) {
    showToast(`⚠️ Insufficient purse! ${team.shortCode} has ₹${remaining.toFixed(2)} Cr left.`);
    return;
  }
  player.status = "SOLD";
  player.soldToTeamId = team.id;
  player.soldPrice = price;
  player.currentBid = price;
  team.spentPurse = (team.spentPurse || 0) + price;
  saveToFirebase();
  renderAll();
  showToast(`✅ ${player.name} added to ${team.name} for ₹${price.toFixed(2)} Cr!`);
}

// --- PLAYER ROSTER ENGINE ---
function renderPlayers() {
  const container = document.getElementById("playersTableContainer");
  const isMaster = isMasterAdminMode();
  container.innerHTML = `
    <table>
      <thead>
        <tr>
          <th>Player</th>
          <th>Role</th>
          <th>Country</th>
          <th>Base Price</th>
          <th>Status</th>
          <th>Set</th>
          <th>Action</th>
        </tr>
      </thead>
      <tbody>
        ${getActiveTourneyPlayers().map(p => `
          <tr>
            <td><strong>${p.name}</strong></td>
            <td>${p.role}</td>
            <td>${p.country}</td>
            <td>₹${p.basePrice.toFixed(2)} Cr</td>
            <td><span class="chip" style="color: ${p.status === 'SOLD' ? 'var(--color-green)' : 'var(--color-gold)'}">${p.status}</span></td>
            <td>${p.setName || 'Set 1'} ${p.isFixedSet ? '⭐' : ''}</td>
            <td style="display: flex; gap: 4px; flex-wrap: wrap;">
              <button class="btn btn-sm btn-secondary" onclick="selectActivePlayer('${p.id}')">Stage</button>
              ${isMaster ? `<button class="btn btn-sm btn-secondary" onclick="editPlayer('${p.id}')" title="Edit Player">✏️</button><button class="btn btn-sm btn-danger" onclick="deletePlayer('${p.id}')" title="Delete Player">🗑️</button>` : ''}
            </td>
          </tr>
        `).join("")}
      </tbody>
    </table>
  `;
}

// --- MASTER MODE FULL CRUD HELPERS ---
function editTournament(tourneyId) {
  const t = state.tournaments.find(x => x.id === tourneyId);
  if (!t) return;
  const newName = prompt("Edit Tournament Name:", t.name);
  if (newName === null) return;
  const newPurse = parseFloat(prompt("Edit Default Purse (Cr):", t.defaultPurse));
  if (!isNaN(newPurse) && newPurse > 0) t.defaultPurse = newPurse;
  if (newName.trim()) t.name = newName.trim();
  saveToFirebase();
  renderAll();
  showToast("✅ Tournament updated!");
}

function editTeam(teamId) {
  const t = state.teams.find(x => x.id === teamId);
  if (!t) return;
  const newName = prompt("Edit Team Name:", t.name);
  if (newName === null) return;
  const newCode = prompt("Edit Short Code:", t.shortCode);
  const newPurse = parseFloat(prompt("Edit Total Purse (Cr):", t.totalPurse));
  if (newName.trim()) t.name = newName.trim();
  if (newCode && newCode.trim()) t.shortCode = newCode.trim().toUpperCase();
  if (!isNaN(newPurse) && newPurse > 0) t.totalPurse = newPurse;
  saveToFirebase();
  renderAll();
  showToast("✅ Team updated!");
}

function deleteTeam(teamId) {
  const t = state.teams.find(x => x.id === teamId);
  if (!t || !confirm(`Delete team '${t.name}'?`)) return;
  state.teams = state.teams.filter(x => x.id !== teamId);
  state.players = state.players.map(p => p.soldToTeamId === teamId ? { ...p, soldToTeamId: null, soldPrice: null, status: "UP_NEXT" } : p);
  saveToFirebase();
  renderAll();
  showToast(`🗑️ Team '${t.name}' deleted!`);
}

function editPlayer(playerId) {
  const p = state.players.find(x => x.id === playerId);
  if (!p) return;
  const newName = prompt("Edit Player Name:", p.name);
  if (newName === null) return;
  const newBase = parseFloat(prompt("Edit Base Price (Cr):", p.basePrice));
  if (newName.trim()) p.name = newName.trim();
  if (!isNaN(newBase) && newBase > 0) p.basePrice = newBase;
  saveToFirebase();
  renderAll();
  showToast("✅ Player updated!");
}

function deletePlayer(playerId) {
  const p = state.players.find(x => x.id === playerId);
  if (!p || !confirm(`Delete player '${p.name}'?`)) return;
  if (p.status === "SOLD" && p.soldToTeamId) {
    const team = state.teams.find(t => t.id === p.soldToTeamId);
    if (team) team.spentPurse = Math.max(0, team.spentPurse - (p.soldPrice || p.currentBid || 0));
  }
  state.players = state.players.filter(x => x.id !== playerId);
  saveToFirebase();
  renderAll();
  showToast(`🗑️ Player '${p.name}' deleted!`);
}

function selectActivePlayer(playerId) {
  state.activePlayerId = playerId;
  state.timerSeconds = 15;
  saveToFirebase();
  document.querySelector('[data-tab="tab-auction"]').click();
  showToast("Player selected on Auction Stage!");
}

// --- LIVE SCORER ENGINE ---
function copyScorerCodeFromTab() {
  const tourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
  const code = tourney ? (tourney.scorerInviteCode || "SC8K2M") : "SC8K2M";
  copyText(code, "Scorer Invite Code");
}

function extractYouTubeVideoId(input) {
  if (!input) return null;
  const trimmed = input.trim();
  if (trimmed.length === 11 && !trimmed.includes('/') && !trimmed.includes('?') && !trimmed.includes('&')) {
    return trimmed;
  }
  const youtuBe = trimmed.match(/(?:https?:\/\/)?(?:www\.)?youtu\.be\/([a-zA-Z0-9_-]{11})/);
  if (youtuBe) return youtuBe[1];
  const watch = trimmed.match(/[?&]v=([a-zA-Z0-9_-]{11})/);
  if (watch) return watch[1];
  const live = trimmed.match(/(?:live|embed)\/([a-zA-Z0-9_-]{11})/);
  if (live) return live[1];
  return null;
}

function updateMatchLiveStreamUrl(url) {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;
  match.liveStreamUrl = (url || "").trim();
  saveToFirebase();
  renderLiveScorer();
  showToast("📺 YouTube Live stream updated!");
}

function promptSetLiveStream() {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;
  const current = match.liveStreamUrl || "";
  const input = prompt("Enter YouTube Live stream link, video URL, or Video ID (leave blank to remove):", current);
  if (input !== null) {
    updateMatchLiveStreamUrl(input);
  }
}

function renderLiveScorer() {
  const activeTourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
  const tabCodeEl = document.getElementById("tabScorerCodeVal");
  if (tabCodeEl && activeTourney) {
    tabCodeEl.innerText = activeTourney.scorerInviteCode || "SC8K2M";
  }

  const tourneyMatches = getActiveTourneyMatches();
  const activeMatch = tourneyMatches.find(m => m.id === state.activeMatchId) || tourneyMatches[0] || null;
  if (!activeMatch) {
    const batNameEl = document.getElementById("scorerBattingTeamName");
    if (batNameEl) batNameEl.innerText = "No Matches Yet";
    document.getElementById("scorerScoreText").innerText = "0 / 0";
    const ovEl = document.getElementById("scorerOversText");
    if (ovEl) ovEl.innerText = "(0.0 / 0 Overs)";
    const tBox = document.getElementById("targetRequirementBox");
    if (tBox) tBox.innerHTML = `<div style="color: var(--color-text-sub); font-size: 0.85rem;">Create an Upcoming match or Auto-Schedule below.</div>`;
    const cCont = document.getElementById("cricbuzzCreaseContainer");
    if (cCont) {
      let filterBar = document.getElementById("webScorerMatchBar");
      if (!filterBar && cCont.parentElement) {
        filterBar = document.createElement("div");
        filterBar.id = "webScorerMatchBar";
        cCont.parentElement.insertBefore(filterBar, cCont);
      }
      if (filterBar) {
        const canReset = state.currentUser.role === "ADMIN_AUCTIONEER" || isMasterAdminMode();
        filterBar.innerHTML = `
          <div style="background: rgba(15,23,42,0.7); border: 1px solid var(--color-border); border-radius: 10px; padding: 10px; margin-bottom: 12px;">
            <div style="display: flex; gap: 6px; flex-wrap: wrap; align-items: center; justify-content: space-between;">
              <div style="display: flex; gap: 6px; flex-wrap: wrap;">
                <button class="btn btn-sm btn-gold" onclick="state._webMatchFilter='ALL'; renderLiveScorer()">All (0)</button>
                <button class="btn btn-sm btn-secondary" onclick="state._webMatchFilter='UPCOMING'; renderLiveScorer()">Upcoming (0) 📅</button>
                <button class="btn btn-sm btn-secondary" onclick="state._webMatchFilter='LIVE'; renderLiveScorer()">Live (0) 🔴</button>
                <button class="btn btn-sm btn-secondary" onclick="state._webMatchFilter='COMPLETED'; renderLiveScorer()">Recent (0) 🏆</button>
              </div>
              <div style="display: flex; gap: 6px; flex-wrap: wrap;">
                <button class="btn btn-sm btn-gold" onclick="createUpcomingMatchWeb()">+ Upcoming / TBD</button>
                <button class="btn btn-sm btn-secondary" onclick="generateRoundRobinScheduleWeb()">📅 Auto-Schedule</button>
                <button class="btn btn-sm btn-secondary" onclick="manageTeamGroupsWeb()">👥 Groups</button>
                ${canReset ? `<button class="btn btn-sm btn-danger" onclick="resetAllMatchesForTournamentWeb()">🗑️ Reset Matches</button>` : ''}
              </div>
            </div>
          </div>
        `;
      }
      cCont.innerHTML = "";
    }
    syncScorerSelectors();
    return;
  }
  const currentInnings = activeMatch.currentInnings || 1;
  const battingTeamId = currentInnings === 1 ? activeMatch.teamAId : activeMatch.teamBId;
  const bowlingTeamId = currentInnings === 1 ? activeMatch.teamBId : activeMatch.teamAId;
  const battingTeam = state.teams.find(t => t.id === battingTeamId);
  const bowlingTeam = state.teams.find(t => t.id === bowlingTeamId);

  const runs = currentInnings === 1 ? (activeMatch.teamARuns || 0) : (activeMatch.teamBRuns || 0);
  const wkts = currentInnings === 1 ? (activeMatch.teamAWickets || 0) : (activeMatch.teamBWickets || 0);
  const overs = currentInnings === 1 ? (activeMatch.teamAOversBatted || 0.0) : (activeMatch.teamBOversBatted || 0.0);

  document.getElementById("scorerBattingTeamName").innerText = `${battingTeam ? battingTeam.name : 'Batting Team'} (Inn ${currentInnings})`;
  document.getElementById("scorerScoreText").innerText = `${runs} / ${wkts}`;
  document.getElementById("scorerOversText").innerText = `(${overs} / ${activeMatch.totalOvers || 20} Overs)`;

  const streamCard = document.getElementById("ytLiveStreamContainer");
  if (streamCard) {
    if (activeMatch.liveStreamUrl) {
      const vidId = extractYouTubeVideoId(activeMatch.liveStreamUrl);
      streamCard.style.display = "block";
      streamCard.innerHTML = `
        <div style="background: var(--bg-card); border: 1px solid rgba(255,0,0,0.4); border-radius: 12px; padding: 10px; margin-bottom: 14px;">
          <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px;">
            <div style="display: flex; align-items: center; gap: 6px; font-weight: bold; font-size: 0.85rem; color: #FFF;">
              <span style="display: inline-block; width: 8px; height: 8px; border-radius: 50%; background: #FF0000;"></span>
              YOUTUBE LIVE STREAM 🔴
            </div>
            <div style="display: flex; gap: 6px;">
              <button class="btn btn-sm btn-secondary" onclick="window.open('${vidId ? 'https://www.youtube.com/watch?v=' + vidId : activeMatch.liveStreamUrl}', '_blank')" style="font-size: 0.75rem;">Watch on YouTube ↗</button>
              <button class="btn btn-sm btn-secondary" onclick="promptSetLiveStream()" style="font-size: 0.75rem;">Edit</button>
            </div>
          </div>
          ${vidId ? `
            <div style="position: relative; padding-bottom: 56.25%; height: 0; overflow: hidden; border-radius: 8px;">
              <iframe style="position: absolute; top:0; left: 0; width: 100%; height: 100%; border: 0;" src="https://www.youtube-nocookie.com/embed/${vidId}?autoplay=1&playsinline=1" allowfullscreen></iframe>
            </div>
          ` : `
            <p style="font-size: 0.8rem; color: var(--color-text-sub);">Stream URL: <a href="${activeMatch.liveStreamUrl}" target="_blank" style="color: var(--color-gold);">${activeMatch.liveStreamUrl}</a></p>
          `}
        </div>
      `;
    } else {
      streamCard.style.display = "none";
    }
  }

  const targetBox = document.getElementById("targetRequirementBox");
  if (targetBox) {
    if (activeMatch.status === "COMPLETED") {
      targetBox.innerHTML = `
        <div style="color: var(--color-gold); font-weight: 900; font-size: 1.15rem;">✨ 🏆 VICTORY! 🏆 ✨</div>
        <div style="color: #86efac; font-size: 0.9rem; font-weight: 800;">${activeMatch.resultSummary || "Match Concluded!"}</div>
      `;
    } else if (currentInnings === 2) {
      const target = (activeMatch.teamARuns || 0) + 1;
      const need = Math.max(0, target - (activeMatch.teamBRuns || 0));
      const inn2Legal = (state.ballRecords || []).filter(b => b.matchId === activeMatch.id && (b.innings || 1) === 2 && b.extraType !== "WIDE" && b.extraType !== "NO_BALL").length;
      const ballsRem = Math.max(0, (activeMatch.totalOvers || 20) * 6 - inn2Legal);
      const rrr = ballsRem > 0 ? ((need * 6) / ballsRem).toFixed(2) : "0.00";
      targetBox.innerHTML = `
        <div style="color: var(--color-green); font-weight: 900; font-size: 1.1rem;">TARGET: ${target}</div>
        <div style="color: #FFF; font-size: 0.85rem; font-weight: 700;">Need ${need} runs in ${ballsRem} balls • RRR: ${rrr}</div>
      `;
    } else {
      targetBox.innerHTML = `
        <div style="color: var(--color-gold); font-size: 0.85rem; font-weight: 700;">1st Innings in Progress</div>
      `;
    }
  }

  // --- Always-visible Match Filter (All/Upcoming/Live/Recent) & Schedule/Groups Toolbar ---
  const creaseContainer = document.getElementById("cricbuzzCreaseContainer");
  if (creaseContainer) {
    let filterBar = document.getElementById("webScorerMatchBar");
    if (!filterBar && creaseContainer.parentElement) {
      filterBar = document.createElement("div");
      filterBar.id = "webScorerMatchBar";
      creaseContainer.parentElement.insertBefore(filterBar, creaseContainer);
    }
    if (filterBar) {
      if (!state._webMatchFilter) state._webMatchFilter = "ALL";
      const allTourneyMatches = state.matches.filter(m => !activeTourney || m.tournamentId === activeTourney.id);
      const upCnt = allTourneyMatches.filter(m => m.status === "UPCOMING" || m.status === "SCHEDULED").length;
      const liveCnt = allTourneyMatches.filter(m => m.status !== "COMPLETED" && m.status !== "UPCOMING" && m.status !== "SCHEDULED").length;
      const recCnt = allTourneyMatches.filter(m => m.status === "COMPLETED").length;
      const f = state._webMatchFilter;
      const filteredMatches = allTourneyMatches.filter(m => {
        if (f === "UPCOMING") return m.status === "UPCOMING" || m.status === "SCHEDULED";
        if (f === "LIVE") return m.status !== "COMPLETED" && m.status !== "UPCOMING" && m.status !== "SCHEDULED";
        if (f === "COMPLETED") return m.status === "COMPLETED";
        return true;
      });
      filterBar.innerHTML = `
        <div style="background: rgba(15,23,42,0.7); border: 1px solid var(--color-border); border-radius: 10px; padding: 10px; margin-bottom: 12px;">
          <div style="display: flex; gap: 6px; flex-wrap: wrap; align-items: center; justify-content: space-between; margin-bottom: 8px;">
            <div style="display: flex; gap: 6px; flex-wrap: wrap;">
              <button class="btn btn-sm ${f === 'ALL' ? 'btn-gold' : 'btn-secondary'}" onclick="state._webMatchFilter='ALL'; renderLiveScorer()">All (${allTourneyMatches.length})</button>
              <button class="btn btn-sm ${f === 'UPCOMING' ? 'btn-gold' : 'btn-secondary'}" onclick="state._webMatchFilter='UPCOMING'; renderLiveScorer()">Upcoming (${upCnt}) 📅</button>
              <button class="btn btn-sm ${f === 'LIVE' ? 'btn-gold' : 'btn-secondary'}" onclick="state._webMatchFilter='LIVE'; renderLiveScorer()">Live (${liveCnt}) 🔴</button>
              <button class="btn btn-sm ${f === 'COMPLETED' ? 'btn-gold' : 'btn-secondary'}" onclick="state._webMatchFilter='COMPLETED'; renderLiveScorer()">Recent (${recCnt}) 🏆</button>
            </div>
            <div style="display: flex; gap: 6px; flex-wrap: wrap;">
              <button class="btn btn-sm btn-gold" onclick="createUpcomingMatchWeb()">+ Upcoming / TBD</button>
              <button class="btn btn-sm btn-secondary" onclick="generateRoundRobinScheduleWeb()">📅 Auto-Schedule</button>
              <button class="btn btn-sm btn-secondary" onclick="manageTeamGroupsWeb()">👥 Groups</button>
              ${(state.currentUser.role === "ADMIN_AUCTIONEER" || isMasterAdminMode()) ? `<button class="btn btn-sm btn-danger" onclick="resetAllMatchesForTournamentWeb()">🗑️ Reset All Matches</button>` : ''}
            </div>
          </div>
          ${filteredMatches.length === 0 ? `<div style="font-size: 0.78rem; color: var(--color-text-sub);">No matches in this tab yet.</div>` : `
            <div style="display: flex; gap: 6px; overflow-x: auto; padding-bottom: 4px;">
              ${filteredMatches.map(m => {
                const tA = state.teams.find(t => t.id === m.teamAId)?.shortCode || "TBD";
                const tB = state.teams.find(t => t.id === m.teamBId)?.shortCode || "TBD";
                const isSel = m.id === activeMatch?.id;
                return `<button class="btn btn-sm ${isSel ? 'btn-gold' : 'btn-secondary'}" style="white-space: nowrap;" onclick="state.activeMatchId='${m.id}'; saveToFirebase(); renderLiveScorer();">${tA} vs ${tB} • ${m.status === 'COMPLETED' ? '🏆' : (m.status === 'UPCOMING' || m.status === 'SCHEDULED' ? '📅' : '🔴')}</button>`;
              }).join("")}
            </div>
          `}
        </div>
      `;
    }

    const creaseInfo = getCurrentCreasePlayers(activeMatch);
    const striker = creaseInfo.striker;
    const nonStriker = creaseInfo.nonStriker;
    const bowler = creaseInfo.bowler;

    const matchBalls = (state.ballRecords || []).filter(b => b.matchId === activeMatch.id && b.innings === currentInnings);
    const sBalls = matchBalls.filter(b => b.strikerId === striker.id);
    const sRuns = sBalls.reduce((acc, b) => acc + (b.runsScored || 0), 0);
    const sFaced = sBalls.filter(b => b.extraType !== 'WIDE').length;
    const s4s = sBalls.filter(b => b.runsScored === 4).length;
    const s6s = sBalls.filter(b => b.runsScored === 6).length;
    const sSR = sFaced > 0 ? ((sRuns * 100) / sFaced).toFixed(1) : "0.0";

    const nsBalls = nonStriker ? matchBalls.filter(b => b.strikerId === nonStriker.id) : [];
    const nsRuns = nsBalls.reduce((acc, b) => acc + (b.runsScored || 0), 0);
    const nsFaced = nsBalls.filter(b => b.extraType !== 'WIDE').length;
    const ns4s = nsBalls.filter(b => b.runsScored === 4).length;
    const ns6s = nsBalls.filter(b => b.runsScored === 6).length;
    const nsSR = nsFaced > 0 ? ((nsRuns * 100) / nsFaced).toFixed(1) : "0.0";

    const bBalls = matchBalls.filter(b => b.bowlerId === bowler.id);
    const bLegal = bBalls.filter(b => b.extraType !== 'WIDE' && b.extraType !== 'NO_BALL').length;
    const bOvers = `${Math.floor(bLegal / 6)}.${bLegal % 6}`;
    const bRuns = bBalls.reduce((acc, b) => acc + (b.runsScored || 0) + (b.extraType === 'WIDE' || b.extraType === 'NO_BALL' ? (b.extraRuns || 1) : 0), 0);
    const bWkts = bBalls.filter(b => b.isWicket && b.dismissalType !== 'RUN_OUT').length;
    const bEcon = bLegal > 0 ? ((bRuns * 6) / bLegal).toFixed(2) : "0.00";

    creaseContainer.innerHTML = `
      <div style="background: rgba(0,0,0,0.3); border-radius: 10px; padding: 12px; margin-bottom: 12px; border: 1px solid rgba(255,215,0,0.25);">
        <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px;">
          <span style="color: var(--color-gold); font-size: 0.8rem; font-weight: 800;">🏏 BATSMEN ON CREASE</span>
          <span style="color: var(--color-text-sub); font-size: 0.75rem;">${battingTeam ? battingTeam.name : ''}</span>
        </div>
        <table style="width: 100%; border-collapse: collapse; font-size: 0.85rem;">
          <thead>
            <tr style="color: var(--color-text-sub); border-bottom: 1px solid rgba(255,255,255,0.1); text-align: right;">
              <th style="text-align: left; padding: 4px;">Batter</th>
              <th style="padding: 4px;">R</th>
              <th style="padding: 4px;">B</th>
              <th style="padding: 4px;">4s</th>
              <th style="padding: 4px;">6s</th>
              <th style="padding: 4px;">SR</th>
            </tr>
          </thead>
          <tbody>
            <tr style="border-bottom: 1px solid rgba(255,255,255,0.05); text-align: right;">
              <td style="text-align: left; padding: 6px 4px; color: #FFF; font-weight: 700;">* ${striker.name}</td>
              <td style="color: var(--color-gold); font-weight: 900; padding: 4px;">${sRuns}</td>
              <td style="color: #DDD; padding: 4px;">${sFaced}</td>
              <td style="color: #DDD; padding: 4px;">${s4s}</td>
              <td style="color: #DDD; padding: 4px;">${s6s}</td>
              <td style="color: var(--color-text-sub); padding: 4px;">${sSR}</td>
            </tr>
            ${nonStriker ? `
            <tr style="text-align: right;">
              <td style="text-align: left; padding: 6px 4px; color: #FFF;">${nonStriker.name} ${activeMatch.isLastPlayerBattingAllowed ? `<button class="btn btn-sm btn-secondary" style="font-size:0.65rem;padding:1px 5px;margin-left:4px;" onclick="setWebNoNonStriker('${activeMatch.id}', true)">Last Man</button>` : ''}</td>
              <td style="color: #FFF; font-weight: 700; padding: 4px;">${nsRuns}</td>
              <td style="color: #DDD; padding: 4px;">${nsFaced}</td>
              <td style="color: #DDD; padding: 4px;">${ns4s}</td>
              <td style="color: #DDD; padding: 4px;">${ns6s}</td>
              <td style="color: var(--color-text-sub); padding: 4px;">${nsSR}</td>
            </tr>
            ` : `
            <tr>
              <td colspan="6" style="text-align: left; padding: 6px 4px; color: #38bdf8; font-weight: 700;">
                ⚡ SOLO BATTING (NO NON-STRIKER)
                <button class="btn btn-sm btn-secondary" style="font-size:0.65rem;padding:1px 6px;margin-left:8px;" onclick="setWebNoNonStriker('${activeMatch.id}', false)">Restore Non-Striker</button>
              </td>
            </tr>
            `}
          </tbody>
        </table>

        <div style="margin-top: 12px; border-top: 1px solid rgba(255,255,255,0.1); padding-top: 10px;">
          <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px;">
            <span style="color: var(--color-blue); font-size: 0.8rem; font-weight: 800;">⚡ CURRENT BOWLER</span>
            <span style="color: var(--color-text-sub); font-size: 0.75rem;">${bowlingTeam ? bowlingTeam.name : ''}</span>
          </div>
          <table style="width: 100%; border-collapse: collapse; font-size: 0.85rem;">
            <thead>
              <tr style="color: var(--color-text-sub); border-bottom: 1px solid rgba(255,255,255,0.1); text-align: right;">
                <th style="text-align: left; padding: 4px;">Bowler</th>
                <th style="padding: 4px;">O</th>
                <th style="padding: 4px;">M</th>
                <th style="padding: 4px;">R</th>
                <th style="padding: 4px;">W</th>
                <th style="padding: 4px;">ECON</th>
              </tr>
            </thead>
            <tbody>
              <tr style="text-align: right;">
                <td style="text-align: left; padding: 6px 4px; color: #FFF; font-weight: 700;">${bowler.name}</td>
                <td style="color: #FFF; padding: 4px;">${bOvers}</td>
                <td style="color: #DDD; padding: 4px;">0</td>
                <td style="color: #FFF; padding: 4px;">${bRuns}</td>
                <td style="color: var(--color-red); font-weight: 900; padding: 4px;">${bWkts}</td>
                <td style="color: var(--color-blue); font-weight: 700; padding: 4px;">${bEcon}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    `;
  }

  const winnerSelect = document.getElementById("directWinnerSelect");
  if (winnerSelect && battingTeam && bowlingTeam) {
    winnerSelect.innerHTML = `
      <option value="${activeMatch.teamAId}">${state.teams.find(t => t.id === activeMatch.teamAId)?.name || 'Team A'}</option>
      <option value="${activeMatch.teamBId}">${state.teams.find(t => t.id === activeMatch.teamBId)?.name || 'Team B'}</option>
      <option value="TIE">TIE / DRAW</option>
    `;
  }

  // Toggle Undo Innings button visibility
  const headerUndoBtn = document.getElementById("headerUndoInningsBtn");
  const keypadUndoBtn = document.getElementById("keypadUndoInningsBtn");
  const canUndoInnings = currentInnings === 2 || activeMatch.status === "COMPLETED";
  if (headerUndoBtn) headerUndoBtn.style.display = canUndoInnings ? "inline-block" : "none";
  if (keypadUndoBtn) keypadUndoBtn.style.display = canUndoInnings ? "inline-block" : "none";
}

function endCurrentInnings() {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;

  const currentInnings = match.currentInnings || 1;
  if (currentInnings === 1) {
    if (!confirm("Are you sure you want to end Innings 1 now? This will declare the batting team and set the target for Innings 2.")) return;
    match.currentInnings = 2;
    match.status = "LIVE_INNINGS_2";
    showToast(`🏁 Innings 1 Ended! Target: ${(match.teamARuns || 0) + 1} runs. (Use 'Undo Innings' to revert)`);
  } else {
    if (!confirm("Are you sure you want to end Innings 2 and complete the match?")) return;
    match.status = "COMPLETED";
    if ((match.teamBRuns || 0) > (match.teamARuns || 0)) {
      match.winnerTeamId = match.teamBId;
      match.resultSummary = `${state.teams.find(t => t.id === match.teamBId)?.name || 'Team B'} won`;
    } else if ((match.teamARuns || 0) > (match.teamBRuns || 0)) {
      match.winnerTeamId = match.teamAId;
      const margin = (match.teamARuns || 0) - (match.teamBRuns || 0);
      match.resultSummary = `${state.teams.find(t => t.id === match.teamAId)?.name || 'Team A'} won by ${margin} runs`;
    } else {
      match.winnerTeamId = "TIE";
      match.resultSummary = "Match Tied";
    }
    showToast(`🏆 ${match.resultSummary}`);
  }

  saveToFirebase();
  renderLiveScorer();
}

function recalculateMatchFromBalls(match) {
  const matchBalls = (state.ballRecords || []).filter(b => b.matchId === match.id);
  const inn1Balls = matchBalls.filter(b => b.innings === 1);
  const inn2Balls = matchBalls.filter(b => b.innings === 2);

  const teamARuns = inn1Balls.reduce((acc, b) => acc + (b.runsScored || 0) + (b.extraRuns || 0), 0);
  const teamAWkts = inn1Balls.filter(b => b.isWicket).length;
  const legal1 = inn1Balls.filter(b => b.extraType !== 'WIDE' && b.extraType !== 'NO_BALL').length;
  const teamAOvers = Math.floor(legal1 / 6) + ((legal1 % 6) / 10.0);

  const teamBRuns = inn2Balls.reduce((acc, b) => acc + (b.runsScored || 0) + (b.extraRuns || 0), 0);
  const teamBWkts = inn2Balls.filter(b => b.isWicket).length;
  const legal2 = inn2Balls.filter(b => b.extraType !== 'WIDE' && b.extraType !== 'NO_BALL').length;
  const teamBOvers = Math.floor(legal2 / 6) + ((legal2 % 6) / 10.0);

  match.teamARuns = teamARuns;
  match.teamAWickets = teamAWkts;
  match.teamAOversBatted = parseFloat(teamAOvers.toFixed(1));

  match.teamBRuns = teamBRuns;
  match.teamBWickets = teamBWkts;
  match.teamBOversBatted = parseFloat(teamBOvers.toFixed(1));

  match.currentInnings = inn2Balls.length > 0 ? 2 : 1;
  match.status = match.currentInnings === 2 ? "LIVE_INNINGS_2" : "LIVE_INNINGS_1";
  match.winnerTeamId = null;
  match.resultSummary = "";
}

function undoEndInnings() {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;

  const matchBalls = (state.ballRecords || []).filter(b => b.matchId === match.id);
  if (matchBalls.length > 0) {
    if (!confirm("Undo the last ball that concluded the innings/match and resume scoring?")) return;
    const lastBall = matchBalls[matchBalls.length - 1];
    state.ballRecords = state.ballRecords.filter(b => b.id !== lastBall.id);
    recalculateMatchFromBalls(match);
    showToast(`↩️ Reopened in Innings ${match.currentInnings}! Last ball removed.`);
  } else {
    match.currentInnings = 1;
    match.status = "LIVE_INNINGS_1";
    match.winnerTeamId = null;
    match.resultSummary = "";
    showToast("↩️ Innings 1 Reopened!");
  }

  saveToFirebase();
  renderLiveScorer();
}

function getMatchSquad(match, teamId) {
  const sold = state.players.filter(p => p.soldToTeamId === teamId);
  if (sold.length > 0) return sold;
  const tourneyPlayers = state.players.filter(p => p.tournamentId === match.tournamentId);
  const mid = Math.max(1, Math.floor(tourneyPlayers.length / 2));
  return teamId === match.teamAId ? tourneyPlayers.slice(0, mid) : tourneyPlayers.slice(mid);
}

function getAllOutWicketsThreshold(match, teamId) {
  const squad = getMatchSquad(match, teamId);
  const squadCount = squad.length > 0 ? squad.length : 11;
  return match.isLastPlayerBattingAllowed ? squadCount : Math.max(1, squadCount - 1);
}

function recordBallRun(runs) {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;

  const currentInnings = match.currentInnings || 1;
  const battingTeamId = currentInnings === 1 ? match.teamAId : match.teamBId;
  const bowlingTeamId = currentInnings === 1 ? match.teamBId : match.teamAId;
  const battingSquad = getMatchSquad(match, battingTeamId);
  const bowlingSquad = getMatchSquad(match, bowlingTeamId);

  const striker = battingSquad[0] || { id: "p1" };
  const nonStriker = battingSquad[1] || { id: "p2" };
  const bowler = bowlingSquad[0] || { id: "b1" };

  if (currentInnings === 1) {
    match.teamARuns = (match.teamARuns || 0) + runs;
    match.teamAOversBatted = parseFloat((((match.teamAOversBatted || 0) * 10 + 1) / 10).toFixed(1));
    if (match.teamAOversBatted % 1 >= 0.6) {
      match.teamAOversBatted = Math.floor(match.teamAOversBatted) + 1.0;
    }

    if (!Array.isArray(state.ballRecords)) state.ballRecords = [];
    state.ballRecords.push({
      id: "ball_" + Date.now() + "_" + Math.floor(Math.random() * 1000),
      matchId: match.id,
      innings: 1,
      overNumber: Math.floor(match.teamAOversBatted),
      ballNumber: Math.round((match.teamAOversBatted % 1) * 10),
      strikerId: striker.id,
      nonStrikerId: nonStriker.id,
      bowlerId: bowler.id,
      runsScored: runs,
      isExtra: false,
      extraType: "NONE",
      extraRuns: 0,
      isWicket: false,
      timestamp: Date.now()
    });

    if (match.teamAOversBatted >= (match.totalOvers || 20)) {
      match.currentInnings = 2;
      match.status = "LIVE_INNINGS_2";
      showToast(`🏁 Innings 1 Overs Complete! Target: ${(match.teamARuns || 0) + 1}`);
    }
  } else {
    match.teamBRuns = (match.teamBRuns || 0) + runs;
    match.teamBOversBatted = parseFloat((((match.teamBOversBatted || 0) * 10 + 1) / 10).toFixed(1));
    if (match.teamBOversBatted % 1 >= 0.6) {
      match.teamBOversBatted = Math.floor(match.teamBOversBatted) + 1.0;
    }

    if (!Array.isArray(state.ballRecords)) state.ballRecords = [];
    state.ballRecords.push({
      id: "ball_" + Date.now() + "_" + Math.floor(Math.random() * 1000),
      matchId: match.id,
      innings: 2,
      overNumber: Math.floor(match.teamBOversBatted),
      ballNumber: Math.round((match.teamBOversBatted % 1) * 10),
      strikerId: striker.id,
      nonStrikerId: nonStriker.id,
      bowlerId: bowler.id,
      runsScored: runs,
      isExtra: false,
      extraType: "NONE",
      extraRuns: 0,
      isWicket: false,
      timestamp: Date.now()
    });

    const target = (match.teamARuns || 0) + 1;
    if (match.teamBRuns >= target) {
      match.status = "COMPLETED";
      match.winnerTeamId = match.teamBId;
      const teamB = state.teams.find(t => t.id === match.teamBId)?.name || 'Team B';
      const allOutWkts = getAllOutWicketsThreshold(match, match.teamBId);
      const wktsLeft = Math.max(1, allOutWkts - (match.teamBWickets || 0));
      match.resultSummary = `${teamB} won by ${wktsLeft} wickets`;
      showToast(`🏆 ${match.resultSummary}`);
    } else if (match.teamBOversBatted >= (match.totalOvers || 20)) {
      match.status = "COMPLETED";
      if (match.teamBRuns > match.teamARuns) {
        match.winnerTeamId = match.teamBId;
        match.resultSummary = `${state.teams.find(t => t.id === match.teamBId)?.name || 'Team B'} won`;
      } else if (match.teamARuns > match.teamBRuns) {
        match.winnerTeamId = match.teamAId;
        const runMargin = match.teamARuns - match.teamBRuns;
        match.resultSummary = `${state.teams.find(t => t.id === match.teamAId)?.name || 'Team A'} won by ${runMargin} runs`;
      } else {
        match.winnerTeamId = "TIE";
        match.resultSummary = "Match Tied";
      }
      showToast(`🏆 ${match.resultSummary}`);
    }
  }

  saveToFirebase();
  renderLiveScorer();
}

function openRecordWicketModal() {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;

  const currentInnings = match.currentInnings || 1;
  const battingTeamId = currentInnings === 1 ? match.teamAId : match.teamBId;
  const squad = getMatchSquad(match, battingTeamId);
  const currentWkts = currentInnings === 1 ? (match.teamAWickets || 0) : (match.teamBWickets || 0);
  const allOutWkts = getAllOutWicketsThreshold(match, battingTeamId);
  const isAllOutAfter = (currentWkts + 1) >= allOutWkts;

  const outSelect = document.getElementById("wicketOutPlayerSelect");
  if (outSelect) {
    outSelect.innerHTML = squad.map((p, idx) => `
      <option value="${p.id}">${idx === 0 ? '🏏 Striker: ' : idx === 1 ? '👤 Non-Striker: ' : ''}${p.name} (${p.role || 'Player'})</option>
    `).join("");
  }

  const nextSelect = document.getElementById("wicketNextBatsmanSelect");
  const nextGroup = document.getElementById("wicketNextBatsmanGroup");
  const allOutNotice = document.getElementById("wicketAllOutNotice");

  if (isAllOutAfter || squad.length <= 2) {
    if (nextGroup) nextGroup.style.display = "none";
    if (allOutNotice) allOutNotice.style.display = "block";
  } else {
    if (nextGroup) nextGroup.style.display = "block";
    if (allOutNotice) allOutNotice.style.display = "none";
    if (nextSelect) {
      const remaining = squad.slice(2);
      nextSelect.innerHTML = remaining.length > 0 ? remaining.map(p => `
        <option value="${p.id}">${p.name} (${p.role || 'Player'})</option>
      `).join("") : `<option value="">No other batsmen</option>`;
    }
  }

  openModal("recordWicketModal");
}

function confirmRecordWicket() {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;

  const currentInnings = match.currentInnings || 1;
  const battingTeamId = currentInnings === 1 ? match.teamAId : match.teamBId;
  const allOutWkts = getAllOutWicketsThreshold(match, battingTeamId);

  const bowlingTeamId = currentInnings === 1 ? match.teamBId : match.teamAId;
  const battingSquad = getMatchSquad(match, battingTeamId);
  const bowlingSquad = getMatchSquad(match, bowlingTeamId);
  const striker = battingSquad[0] || { id: "p1" };
  const nonStriker = battingSquad[1] || { id: "p2" };
  const bowler = bowlingSquad[0] || { id: "b1" };
  const outPlayerId = document.getElementById("wicketOutPlayerSelect") ? document.getElementById("wicketOutPlayerSelect").value : (striker ? striker.id : "");
  const dismissalType = document.getElementById("wicketDismissalType") ? document.getElementById("wicketDismissalType").value : "CAUGHT";

  if (currentInnings === 1) {
    match.teamAWickets = (match.teamAWickets || 0) + 1;
    match.teamAOversBatted = parseFloat((((match.teamAOversBatted || 0) * 10 + 1) / 10).toFixed(1));
    if (match.teamAOversBatted % 1 >= 0.6) {
      match.teamAOversBatted = Math.floor(match.teamAOversBatted) + 1.0;
    }

    if (!Array.isArray(state.ballRecords)) state.ballRecords = [];
    state.ballRecords.push({
      id: "ball_" + Date.now() + "_" + Math.floor(Math.random() * 1000),
      matchId: match.id,
      innings: 1,
      overNumber: Math.floor(match.teamAOversBatted),
      ballNumber: Math.round((match.teamAOversBatted % 1) * 10),
      strikerId: striker.id,
      nonStrikerId: nonStriker.id,
      bowlerId: bowler.id,
      runsScored: 0,
      isExtra: false,
      extraType: "NONE",
      extraRuns: 0,
      isWicket: true,
      dismissalType: dismissalType,
      batsmanOutId: outPlayerId,
      timestamp: Date.now()
    });

    if (match.teamAWickets >= allOutWkts || match.teamAOversBatted >= (match.totalOvers || 20)) {
      match.currentInnings = 2;
      match.status = "LIVE_INNINGS_2";
      showToast(`🏁 ALL OUT! Innings 1 Concluded. Target: ${(match.teamARuns || 0) + 1} runs`);
    } else {
      showToast(`🚨 Wicket recorded! (${match.teamAWickets}/${allOutWkts})`);
    }
  } else {
    match.teamBWickets = (match.teamBWickets || 0) + 1;
    match.teamBOversBatted = parseFloat((((match.teamBOversBatted || 0) * 10 + 1) / 10).toFixed(1));
    if (match.teamBOversBatted % 1 >= 0.6) {
      match.teamBOversBatted = Math.floor(match.teamBOversBatted) + 1.0;
    }

    if (!Array.isArray(state.ballRecords)) state.ballRecords = [];
    state.ballRecords.push({
      id: "ball_" + Date.now() + "_" + Math.floor(Math.random() * 1000),
      matchId: match.id,
      innings: 2,
      overNumber: Math.floor(match.teamBOversBatted),
      ballNumber: Math.round((match.teamBOversBatted % 1) * 10),
      strikerId: striker.id,
      nonStrikerId: nonStriker.id,
      bowlerId: bowler.id,
      runsScored: 0,
      isExtra: false,
      extraType: "NONE",
      extraRuns: 0,
      isWicket: true,
      dismissalType: dismissalType,
      batsmanOutId: outPlayerId,
      timestamp: Date.now()
    });

    if (match.teamBWickets >= allOutWkts || match.teamBOversBatted >= (match.totalOvers || 20)) {
      match.status = "COMPLETED";
      if ((match.teamBRuns || 0) > (match.teamARuns || 0)) {
        match.winnerTeamId = match.teamBId;
        match.resultSummary = `${state.teams.find(t => t.id === match.teamBId)?.name || 'Team B'} won`;
      } else if ((match.teamARuns || 0) > (match.teamBRuns || 0)) {
        match.winnerTeamId = match.teamAId;
        const runMargin = match.teamARuns - match.teamBRuns;
        match.resultSummary = `${state.teams.find(t => t.id === match.teamAId)?.name || 'Team A'} won by ${runMargin} runs`;
      } else {
        match.winnerTeamId = "TIE";
        match.resultSummary = "Match Tied";
      }
      showToast(`🏆 ${match.resultSummary}`);
    } else {
      showToast(`🚨 Wicket recorded! (${match.teamBWickets}/${allOutWkts})`);
    }
  }

  saveToFirebase();
  closeModal("recordWicketModal");
  renderLiveScorer();
}

function recordWicket() {
  openRecordWicketModal();
}

function undoLastBall() {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;

  const matchBalls = (state.ballRecords || []).filter(b => b.matchId === match.id);
  if (matchBalls.length === 0) {
    showToast("No balls to undo");
    return;
  }

  const lastBall = matchBalls[matchBalls.length - 1];
  state.ballRecords = state.ballRecords.filter(b => b.id !== lastBall.id);
  recalculateMatchFromBalls(match);

  saveToFirebase();
  renderLiveScorer();
  showToast("↩️ Last ball undone");
}

function submitDirectEndMatch() {
  const winnerId = document.getElementById("directWinnerSelect").value;
  const marginType = document.getElementById("directMarginType").value;
  const marginVal = document.getElementById("directMarginValue").value;

  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;

  const winnerTeam = state.teams.find(t => t.id === winnerId);
  const winnerName = winnerTeam ? winnerTeam.name : "Match Tied";

  match.status = "COMPLETED";
  match.winnerTeamId = winnerId;
  match.resultSummary = winnerId === "TIE" ? "Match Tied!" : `${winnerName} won by ${marginVal} ${marginType.toLowerCase()}`;
  match.teamARuns = parseInt(document.getElementById("directTeamARuns").value) || match.teamARuns;
  match.teamAOversBatted = parseFloat(document.getElementById("directTeamAOvers").value) || match.teamAOversBatted;
  match.teamBRuns = parseInt(document.getElementById("directTeamBRuns").value) || match.teamBRuns;
  match.teamBOversBatted = parseFloat(document.getElementById("directTeamBOvers").value) || match.teamBOversBatted;

  saveToFirebase();
  closeModal("directEndMatchModal");
  showToast(`🏆 ${match.resultSummary}`);
}

// --- POINTS TABLE ENGINE ---
function renderPointsTable() {
  const container = document.getElementById("pointsTableContainer");
  if (!container) return;
  container.innerHTML = `
    <table>
      <thead>
        <tr>
          <th>Team</th>
          <th>P</th>
          <th>W</th>
          <th>L</th>
          <th>PTS</th>
          <th>NRR</th>
        </tr>
      </thead>
      <tbody>
        ${getActiveTourneyTeams().map(t => `
          <tr>
            <td><strong>${t.name}</strong></td>
            <td>0</td>
            <td>0</td>
            <td>0</td>
            <td><strong style="color: var(--color-gold);">0</strong></td>
            <td style="color: var(--color-blue);">+0.000</td>
          </tr>
        `).join("")}
      </tbody>
    </table>
  `;
}

// --- MVP LEADERBOARD ENGINE ---
let currentMvpCategory = 'ALL'; // 'ALL', 'RUNS', 'WKTS'

function setMvpCategory(cat) {
  currentMvpCategory = cat;
  const btnAll = document.getElementById("mvpFilterAll");
  const btnRuns = document.getElementById("mvpFilterRuns");
  const btnWkts = document.getElementById("mvpFilterWkts");
  if (btnAll) btnAll.className = cat === 'ALL' ? 'btn btn-sm' : 'btn btn-sm btn-secondary';
  if (btnRuns) btnRuns.className = cat === 'RUNS' ? 'btn btn-sm' : 'btn btn-sm btn-secondary';
  if (btnWkts) btnWkts.className = cat === 'WKTS' ? 'btn btn-sm' : 'btn btn-sm btn-secondary';
  renderMvpLeaderboard();
}

function renderMvpLeaderboard() {
  const container = document.getElementById("mvpLeaderboardContainer");
  if (!container) return;

  const activeTId = state.activeTournamentId;
  const tourneyMatches = state.matches.filter(m => !activeTId || m.tournamentId === activeTId);
  const matchIds = new Set(tourneyMatches.map(m => m.id));
  const balls = (state.ballRecords || []).filter(b => !activeTId || matchIds.has(b.matchId));
  const tourneyPlayers = state.players.filter(p => !activeTId || p.tournamentId === activeTId);

  const playerStats = tourneyPlayers.map(p => {
    const team = state.teams.find(t => t.id === (p.soldToTeamId || p.teamId));
    const battingBalls = balls.filter(b => b.strikerId === p.id);
    const bowlingBalls = balls.filter(b => b.bowlerId === p.id);

    const runs = battingBalls.reduce((sum, b) => sum + (Number(b.runsScored) || 0), 0);
    const ballsFaced = battingBalls.filter(b => b.extraType !== 'WIDE').length;
    const fours = battingBalls.filter(b => b.runsScored === 4).length;
    const sixes = battingBalls.filter(b => b.runsScored === 6).length;

    const wickets = bowlingBalls.filter(b => b.isWicket && b.dismissalType !== 'RUN_OUT').length;
    const dots = bowlingBalls.filter(b => (b.runsScored || 0) === 0 && (b.extraRuns || 0) === 0).length;

    // CricHeroes MVP formula:
    const mvpPoints = (runs * 1.0) + (fours * 1.0) + (sixes * 2.0) + (wickets * 25.0) + (dots * 1.0);

    return {
      id: p.id,
      name: p.name,
      teamName: team ? team.name : 'Unsold',
      teamShort: team ? team.shortCode : '-',
      role: p.role,
      imageUrl: p.imageUrl,
      runs,
      ballsFaced,
      wickets,
      mvpPoints: Math.round(mvpPoints * 10) / 10
    };
  });

  let sorted = [...playerStats];
  if (currentMvpCategory === 'RUNS') {
    sorted.sort((a, b) => b.runs - a.runs || b.mvpPoints - a.mvpPoints);
  } else if (currentMvpCategory === 'WKTS') {
    sorted.sort((a, b) => b.wickets - a.wickets || b.mvpPoints - a.mvpPoints);
  } else {
    sorted.sort((a, b) => b.mvpPoints - a.mvpPoints || b.runs - a.runs);
  }

  container.innerHTML = `
    <table>
      <thead>
        <tr>
          <th style="width: 50px;">Rank</th>
          <th>Player</th>
          <th>Team</th>
          <th>Role</th>
          <th style="text-align: right;">Runs</th>
          <th style="text-align: right;">Wickets</th>
          <th style="text-align: right;">MVP Points</th>
        </tr>
      </thead>
      <tbody>
        ${sorted.map((p, idx) => `
          <tr>
            <td>
              <span class="chip" style="font-weight: 800; background: ${idx === 0 ? 'var(--color-gold)' : idx === 1 ? '#c0c0c0' : idx === 2 ? '#cd7f32' : 'var(--bg-card)'}; color: ${idx < 3 ? '#000' : 'var(--color-text-main)'};">
                #${idx + 1}
              </span>
            </td>
            <td>
              <div style="display: flex; align-items: center; gap: 8px;">
                <img src="${p.imageUrl || 'https://via.placeholder.com/32'}" onerror="this.src='https://via.placeholder.com/32'" style="width: 32px; height: 32px; border-radius: 50%; object-fit: cover; border: 1px solid rgba(255,255,255,0.1);">
                <strong>${p.name}</strong>
              </div>
            </td>
            <td><span class="chip">${p.teamShort}</span></td>
            <td><small style="color: var(--color-text-sub);">${p.role}</small></td>
            <td style="text-align: right; font-weight: ${currentMvpCategory === 'RUNS' ? '900' : '600'}; color: ${currentMvpCategory === 'RUNS' ? 'var(--color-gold)' : 'inherit'};">${p.runs}</td>
            <td style="text-align: right; font-weight: ${currentMvpCategory === 'WKTS' ? '900' : '600'}; color: ${currentMvpCategory === 'WKTS' ? '#b388ff' : 'inherit'};">${p.wickets}</td>
            <td style="text-align: right; font-weight: 800; color: var(--color-gold); font-size: 1rem;">${p.mvpPoints.toFixed(1)}</td>
          </tr>
        `).join("")}
      </tbody>
    </table>
  `;
}

// --- CODE CLAIMING ENGINE ---
async function submitClaimCode() {
  const code = document.getElementById("claimCodeInput").value.trim().toUpperCase();
  if (!code) {
    showToast("Please enter a code");
    return;
  }

  // If not found in local memory, query Firebase v2/tournaments so cross-device tournaments are discovered instead of creating duplicates
  const hasLocalMatch = state.tournaments.some(t =>
    (t.adminCode || "").toUpperCase() === code ||
    (t.scorerInviteCode || "").toUpperCase() === code ||
    (t.spectatorInviteCode || "").toUpperCase() === code
  ) || state.teams.some(t => (t.inviteCode || "").toUpperCase() === code);

  if (!hasLocalMatch && db) {
    try {
      const snap = await db.ref("v2/tournaments").once("value");
      const allData = snap.val();
      if (allData && typeof allData === "object") {
        Object.keys(allData).forEach(tId => {
          const tObj = allData[tId];
          if (!tObj) return;
          const info = tObj.info || tObj;
          const teamsArr = tObj.teams ? Object.values(tObj.teams) : [];
          const matchesCode =
            (info.adminCode || "").toUpperCase() === code ||
            (info.scorerInviteCode || "").toUpperCase() === code ||
            (info.spectatorInviteCode || "").toUpperCase() === code ||
            teamsArr.some(tm => tm && (tm.inviteCode || "").toUpperCase() === code);
          if (matchesCode) {
            firebaseTourneyCache[tId] = tObj;
            applyStructuredFirebaseData(firebaseTourneyCache);
            listenToSingleTournament(tId);
          }
        });
      }
    } catch (e) {
      console.warn("Firebase code lookup warning:", e);
    }
  }

  // 1. Check if matches Admin Joining Code
  let adminTourney = state.tournaments.find(t => (t.adminCode || "").toUpperCase() === code);
  if (!adminTourney && code.startsWith("ADM")) {
    adminTourney = {
      id: "t_" + Date.now(),
      name: "Tournament (" + code + ")",
      defaultPurse: 100.0,
      maxSlots: 25,
      maxOverseas: 8,
      scorerInviteCode: "SC" + Math.floor(1000 + Math.random() * 9000),
      adminCode: code,
      createdAt: Date.now(),
      creatorDeviceId: getBrowserDeviceId()
    };
    state.tournaments.push(adminTourney);
  }

  if (adminTourney) {
    registerMyTournament(adminTourney.id);
    state.activeTournamentId = adminTourney.id;
    state.currentUser.role = "ADMIN_AUCTIONEER";
    state.currentUser.assignedTeamId = null;
    document.getElementById("userRoleSelect").value = "ADMIN_AUCTIONEER";
    saveToFirebase();
    closeModal("claimCodeModal");
    renderAll();
    showToast(`👑 Admin Access Granted for "${adminTourney.name}"! Registered on this device.`);
    return;
  }

  // 2. Check if matches Team Captain Invite Code
  const matchedTeam = state.teams.find(t => t.inviteCode && t.inviteCode.toUpperCase() === code);
  if (matchedTeam) {
    let parentTourney = state.tournaments.find(t => t.id === matchedTeam.tournamentId);
    if (!parentTourney) {
      parentTourney = {
        id: matchedTeam.tournamentId || ("t_" + Date.now()),
        name: "Tournament (" + matchedTeam.shortCode + ")",
        defaultPurse: 100.0,
        maxSlots: 25,
        maxOverseas: 8,
        scorerInviteCode: "SC" + Math.floor(1000 + Math.random() * 9000),
        adminCode: "ADM" + Math.floor(1000 + Math.random() * 9000),
        createdAt: Date.now(),
        creatorDeviceId: getBrowserDeviceId()
      };
      state.tournaments.push(parentTourney);
    }
    registerMyTournament(parentTourney.id);
    state.activeTournamentId = parentTourney.id;
    state.currentUser.role = "TEAM_CAPTAIN";
    state.currentUser.assignedTeamId = matchedTeam.id;
    document.getElementById("userRoleSelect").value = "TEAM_CAPTAIN";
    saveToFirebase();
    closeModal("claimCodeModal");
    renderAll();
    document.querySelector('[data-tab="tab-auction"]').click();
    showToast(`🎉 Claimed Captain for ${matchedTeam.name}! Bidding locked to your team.`);
    return;
  }

  // 3. Check if matches Scorer Invite Code
  let tourney = state.tournaments.find(t => (t.scorerInviteCode || "").toUpperCase() === code);
  if (!tourney && code.startsWith("SC")) {
    tourney = {
      id: "t_" + Date.now(),
      name: "Scored Tournament (" + code + ")",
      defaultPurse: 100.0,
      maxSlots: 25,
      maxOverseas: 8,
      scorerInviteCode: code,
      adminCode: "ADM" + Math.floor(1000 + Math.random() * 9000),
      createdAt: Date.now(),
      creatorDeviceId: getBrowserDeviceId()
    };
    state.tournaments.push(tourney);
  }

  if (tourney) {
    registerMyTournament(tourney.id);
    state.activeTournamentId = tourney.id;
    state.currentUser.role = "SCORER";
    state.currentUser.assignedTeamId = null;
    document.getElementById("userRoleSelect").value = "SCORER";
    saveToFirebase();
    closeModal("claimCodeModal");
    renderAll();
    document.querySelector('[data-tab="tab-scorer"]').click();
    showToast(`🏆 Scorer Access Granted for "${tourney.name}"! Registered on this device.`);
    return;
  }

  // 4. Check if matches Spectator Invite Code
  let specTourney = state.tournaments.find(t => (t.spectatorInviteCode || "").toUpperCase() === code);
  if (!specTourney && code.startsWith("SPEC")) {
    specTourney = {
      id: "t_" + Date.now(),
      name: "Tournament (" + code + ")",
      defaultPurse: 100.0,
      maxSlots: 25,
      maxOverseas: 8,
      spectatorInviteCode: code,
      scorerInviteCode: "SC" + Math.floor(1000 + Math.random() * 9000),
      adminCode: "ADM" + Math.floor(1000 + Math.random() * 9000),
      createdAt: Date.now(),
      creatorDeviceId: getBrowserDeviceId()
    };
    state.tournaments.push(specTourney);
  }

  if (specTourney) {
    registerMyTournament(specTourney.id);
    state.activeTournamentId = specTourney.id;
    state.currentUser.role = "SPECTATOR";
    state.currentUser.assignedTeamId = null;
    document.getElementById("userRoleSelect").value = "SPECTATOR";
    saveToFirebase();
    closeModal("claimCodeModal");
    renderAll();
    showToast(`👁️ Spectator Access (Read-Only) for "${specTourney.name}"! Registered on this device.`);
    return;
  }

  // 5. Fallback: Any valid code (e.g. 7-character code or custom code)
  if (code.length >= 3) {
    let genTourney = {
      id: "t_" + Date.now(),
      name: "Tournament (" + code + ")",
      defaultPurse: 100.0,
      maxSlots: 25,
      maxOverseas: 8,
      scorerInviteCode: "SC" + Math.floor(1000 + Math.random() * 9000),
      adminCode: code,
      createdAt: Date.now(),
      creatorDeviceId: getBrowserDeviceId()
    };
    state.tournaments.push(genTourney);
    registerMyTournament(genTourney.id);
    state.activeTournamentId = genTourney.id;
    state.currentUser.role = "ADMIN_AUCTIONEER";
    state.currentUser.assignedTeamId = null;
    document.getElementById("userRoleSelect").value = "ADMIN_AUCTIONEER";
    saveToFirebase();
    closeModal("claimCodeModal");
    renderAll();
    showToast(`👑 Access Granted for "${genTourney.name}"! Registered on this device.`);
    return;
  }

  showToast("❌ Invalid joining or invite code!");
}

// --- TOURNAMENTS ENGINE & MODAL HANDLERS ---
function renderTournaments() {
  const listEl = document.getElementById("tournamentsList");
  if (!listEl) return;

  const isMaster = isMasterAdminMode();
  const myTourneyIds = getMyTournamentIds();
  const baseList = isMaster ? state.tournaments : state.tournaments.filter(t => myTourneyIds.includes(t.id));
  const searchQuery = (state._tourneySearch || "").trim().toLowerCase();
  const pinnedIds = JSON.parse(localStorage.getItem("pinned_tourneys") || "[]");

  const sortTourneys = (arr) => [...arr].sort((a, b) => {
    const aPin = pinnedIds.includes(a.id) ? 1 : 0;
    const bPin = pinnedIds.includes(b.id) ? 1 : 0;
    if (aPin !== bPin) return bPin - aPin;
    const aHasTeams = state.teams.some(tm => tm.tournamentId === a.id) ? 1 : 0;
    const bHasTeams = state.teams.some(tm => tm.tournamentId === b.id) ? 1 : 0;
    return bHasTeams - aHasTeams;
  });

  const filteredBySearch = searchQuery ? baseList.filter(t => (t.name || "").toLowerCase().includes(searchQuery)) : baseList;
  const iplTourneys = isMaster ? sortTourneys(filteredBySearch.filter(t => (t.name || "").toLowerCase().includes("ipl"))) : [];
  const mainTourneys = isMaster ? sortTourneys(filteredBySearch.filter(t => !(t.name || "").toLowerCase().includes("ipl"))) : sortTourneys(filteredBySearch);
  const myTournaments = state._iplArchiveOpen ? iplTourneys : mainTourneys;

  const active = baseList.find(t => t.id === state.activeTournamentId) || baseList[0];
  if (active) {
    const titleEl = document.getElementById("activeTourneyTitle");
    if (titleEl) titleEl.innerText = active.name + (isMaster ? " 👑" : "");
    const codeEl = document.getElementById("tourneyScorerCode");
    if (codeEl) codeEl.innerText = active.scorerInviteCode || "SC8K2M";
  } else {
    const titleEl = document.getElementById("activeTourneyTitle");
    if (titleEl) titleEl.innerText = "No Tournament Selected" + (isMaster ? " 👑" : "");
  }

  const searchBarHtml = `
    <div style="display: flex; gap: 8px; align-items: center; margin-bottom: 12px;">
      <input type="text" class="form-control" placeholder="🔍 Search tournaments..." value="${state._tourneySearch || ''}" oninput="state._tourneySearch=this.value; renderTournaments()" style="flex: 1;">
      ${state._iplArchiveOpen ? `<button class="btn btn-sm btn-gold" onclick="state._iplArchiveOpen=false; renderTournaments()">← Back</button>` : ''}
    </div>
  `;

  if (baseList.length === 0) {
    listEl.innerHTML = `
      <div class="card" style="text-align: center; padding: 24px; background: var(--bg-surface); border: 1px dashed var(--color-border);">
        <p style="color: var(--color-gold); font-weight: 700; margin-bottom: 6px; font-size: 1.1rem;">No tournaments joined on this device yet</p>
        <p style="color: var(--color-text-sub); font-size: 0.85rem; max-width: 450px; margin: 0 auto 16px auto;">
          Click <strong>"+ CREATE NEW TOURNAMENT"</strong> below to create your tournament, or enter an Admin / Scorer code above to join an existing tournament.
        </p>
        <button class="btn btn-gold" onclick="openModal('createTourneyModal')" style="font-size: 0.95rem; font-weight: 700; padding: 10px 24px;">+ CREATE NEW TOURNAMENT 🏆</button>
      </div>
    `;
    return;
  }

  const archiveCardHtml = (isMaster && !state._iplArchiveOpen && iplTourneys.length > 0) ? `
    <div class="card" onclick="state._iplArchiveOpen=true; renderTournaments()" style="margin-top: 12px; cursor: pointer; display: flex; justify-content: space-between; align-items: center; background: rgba(255,215,0,0.08); border: 1px solid var(--color-gold);">
      <div>
        <h4 style="color: var(--color-gold); margin: 0;">📁 IPL Archive (${iplTourneys.length})</h4>
        <p style="color: var(--color-text-sub); font-size: 0.78rem; margin: 2px 0 0 0;">Click to open all IPL tournaments</p>
      </div>
      <span style="color: var(--color-gold); font-weight: 800;">Open →</span>
    </div>
  ` : '';

  listEl.innerHTML = searchBarHtml + myTournaments.map(t => {
    const isPinned = pinnedIds.includes(t.id);
    return `
    <div class="card" style="margin-bottom: 12px; display: flex; justify-content: space-between; align-items: center; background: var(--bg-surface);">
      <div>
        <h4 style="color: var(--color-gold); font-size: 1.1rem; margin-bottom: 4px;">${isPinned ? '📌 ' : ''}${t.name} ${t.id === state.activeTournamentId ? '⭐ (Active)' : ''}</h4>
        <p style="color: var(--color-text-sub); font-size: 0.8rem;">
          Purse: ₹${t.defaultPurse} Cr | Max Slots: ${t.maxSlots} | Max Overseas: ${t.maxOverseas}<br>
          <span style="color: var(--color-gold);">🔑 Admin Code: <strong>${t.adminCode || 'ADM2026'}</strong></span> | 
          <span style="color: var(--color-blue);">🏏 Scorer Code: <strong>${t.scorerInviteCode || 'SC8K2M'}</strong></span>
        </p>
      </div>
      <div style="display: flex; gap: 8px; flex-wrap: wrap;">
        <button class="btn btn-sm btn-secondary" onclick="togglePinTournamentWeb('${t.id}')" title="Pin/Unpin">${isPinned ? '📌' : '📍'}</button>
        ${t.id !== state.activeTournamentId ? `<button class="btn btn-sm btn-secondary" onclick="switchActiveTournament('${t.id}')">Select</button>` : ''}
        ${isMaster ? `<button class="btn btn-sm btn-secondary" onclick="editTournament('${t.id}')">Edit ✏️</button><button class="btn btn-sm btn-danger" style="background: var(--color-red); color: white;" onclick="deleteTournament('${t.id}')">Delete 🗑️</button>` : ''}
      </div>
    </div>
  `;
  }).join("") + archiveCardHtml;
}

function deleteTournament(tourneyId) {
  const target = state.tournaments.find(t => t.id === tourneyId);
  const name = target ? target.name : "tournament";
  if (!confirm(`Are you sure you want to permanently delete '${name}' and all associated teams, players, and matches?`)) return;

  state.tournaments = state.tournaments.filter(t => t.id !== tourneyId);
  state.teams = state.teams.filter(t => t.tournamentId !== tourneyId);
  state.players = state.players.filter(p => p.tournamentId !== tourneyId);
  state.matches = state.matches.filter(m => m.tournamentId !== tourneyId);
  state.ballRecords = state.ballRecords.filter(b => b.tournamentId !== tourneyId);
  state.bids = state.bids.filter(b => b.tournamentId !== tourneyId);

  if (state.activeTournamentId === tourneyId) {
    state.activeTournamentId = state.tournaments[0] ? state.tournaments[0].id : "";
  }

  if (db) {
    db.ref("v2/tournaments/" + tourneyId).remove().catch(() => {});
  }

  saveToFirebase();
  renderAll();
  showToast(`🗑️ Tournament '${name}' deleted successfully!`);
}

function switchActiveTournament(tourneyId) {
  state.activeTournamentId = tourneyId;
  saveToFirebase();
  renderAll();
  showToast("Active tournament switched!");
}

function submitCreateTourney() {
  const nameEl = document.getElementById("newTourneyName");
  const name = nameEl ? nameEl.value.trim() : "";
  if (!name) { showToast("Please enter a tournament name"); return; }

  const purseEl = document.getElementById("newTourneyPurse");
  const purse = purseEl ? (parseFloat(purseEl.value) || 100.0) : 100.0;

  const maxSlotsEl = document.getElementById("newTourneyMaxSlots");
  const maxSlots = maxSlotsEl ? (parseInt(maxSlotsEl.value) || 25) : 25;

  const maxOverseasEl = document.getElementById("newTourneyMaxOverseas");
  const maxOverseas = maxOverseasEl ? (parseInt(maxOverseasEl.value) || 8) : 8;

  const scorerInviteCode = "SC" + Math.floor(1000 + Math.random() * 9000).toString();
  const adminCode = "ADM" + Math.floor(1000 + Math.random() * 9000).toString();
  const spectatorInviteCode = "SPEC" + Math.floor(1000 + Math.random() * 9000).toString();

  const newId = "t_" + Date.now();
  const tourney = {
    id: newId,
    name: name,
    defaultPurse: purse,
    maxSlots: maxSlots,
    maxOverseas: maxOverseas,
    scorerInviteCode: scorerInviteCode,
    adminCode: adminCode,
    spectatorInviteCode: spectatorInviteCode,
    createdAt: Date.now(),
    creatorDeviceId: getBrowserDeviceId()
  };

  registerMyTournament(newId);
  if (!state.tournaments) state.tournaments = [];
  state.tournaments.push(tourney);
  state.activeTournamentId = newId;

  try {
    saveToFirebase();
  } catch (err) {
    console.warn("saveToFirebase error during tournament creation:", err);
  }

  closeModal("createTourneyModal");
  if (nameEl) nameEl.value = "";
  renderAll();
  showToast(`🏆 Created Tournament "${name}"! Admin Code: ${adminCode}`);
}

function submitCreateTeam() {
  const name = document.getElementById("newTeamName").value.trim();
  const shortCode = document.getElementById("newTeamShortCode").value.trim().toUpperCase();
  if (!name || !shortCode) { showToast("Please enter team name and short code"); return; }
  const color = document.getElementById("newTeamColor").value || "#FFD700";
  const purse = parseFloat(document.getElementById("newTeamPurse").value) || 100.0;
  const inviteCode = shortCode + Math.floor(1000 + Math.random() * 9000);

  const team = {
    id: "team_" + Date.now(),
    tournamentId: state.activeTournamentId,
    name: name,
    shortCode: shortCode,
    primaryColorHex: color,
    totalPurse: purse,
    spentPurse: 0.0,
    inviteCode: inviteCode
  };

  state.teams.push(team);
  saveToFirebase();
  closeModal("createTeamModal");
  document.getElementById("newTeamName").value = "";
  document.getElementById("newTeamShortCode").value = "";
  renderAll();
  showToast(`🛡️ Team ${name} created! Invite Code: ${inviteCode}`);
}

function submitCreatePlayer() {
  const name = document.getElementById("newPlayerName").value.trim();
  if (!name) { showToast("Please enter player name"); return; }
  const role = document.getElementById("newPlayerRole").value;
  const country = document.getElementById("newPlayerCountry").value.trim() || "India";
  const isOverseas = country.toLowerCase() !== "india";
  const basePrice = parseFloat(document.getElementById("newPlayerBasePrice").value) || 2.0;
  const imageUrl = document.getElementById("newPlayerImageUrl").value.trim() || "https://images.unsplash.com/photo-1531415074968-036ba1b575da?w=500&auto=format&fit=crop&q=60";
  const setName = document.getElementById("newPlayerSetName").value.trim() || "Set 1";
  const stats = document.getElementById("newPlayerStats").value.trim() || "";

  const player = {
    id: "p_" + Date.now(),
    tournamentId: state.activeTournamentId,
    name: name,
    role: role,
    country: country,
    isOverseas: isOverseas,
    basePrice: basePrice,
    currentBid: basePrice,
    highestBidderTeamId: null,
    status: "UP_NEXT",
    imageUrl: imageUrl,
    stats: stats,
    setName: setName,
    isFixedSet: false
  };

  state.players.push(player);
  if (!state.activePlayerId) state.activePlayerId = player.id;
  saveToFirebase();
  closeModal("createPlayerModal");
  document.getElementById("newPlayerName").value = "";
  renderAll();
  showToast(`👤 Player ${name} added!`);
}

function populateMatchModalOptions() {
  const teamASelect = document.getElementById("newMatchTeamA");
  const teamBSelect = document.getElementById("newMatchTeamB");
  if (!teamASelect || !teamBSelect) return;
  const options = getActiveTourneyTeams().map(t => `<option value="${t.id}">${t.name} (${t.shortCode})</option>`).join("");
  teamASelect.innerHTML = options;
  teamBSelect.innerHTML = options;
}

function submitCreateMatch() {
  const teamAId = document.getElementById("newMatchTeamA").value;
  const teamBId = document.getElementById("newMatchTeamB").value;
  if (!teamAId || !teamBId) { showToast("Create teams first!"); return; }
  if (teamAId === teamBId) { showToast("Select two different teams"); return; }
  const overs = parseInt(document.getElementById("newMatchOvers").value) || 20;

  const match = {
    id: "m_" + Date.now(),
    tournamentId: state.activeTournamentId,
    teamAId: teamAId,
    teamBId: teamBId,
    totalOvers: overs,
    status: "LIVE",
    teamARuns: 0,
    teamAWickets: 0,
    teamAOversBatted: 0.0,
    teamBRuns: 0,
    teamBWickets: 0,
    teamBOversBatted: 0.0
  };

  state.matches.push(match);
  state.activeMatchId = match.id;
  saveToFirebase();
  closeModal("createMatchModal");
  renderAll();
  showToast("🏏 Live Match started!");
}

function doSpinWheel() {
  const upNext = getActiveTourneyPlayers().filter(p => p.status === "UP_NEXT");
  const fixedPlayers = upNext.filter(p => p.isFixedSet);
  const totalTeams = getActiveTourneyTeams().length;
  const displayEl = document.getElementById("spinWheelDisplay");

  // Fixed sets must be an exact multiple of the total number of teams
  if (fixedPlayers.length > 0) {
    if (totalTeams > 0 && (fixedPlayers.length < totalTeams || fixedPlayers.length % totalTeams !== 0)) {
      const target = fixedPlayers.length < totalTeams ? totalTeams : Math.ceil(fixedPlayers.length / totalTeams) * totalTeams;
      const deficit = target - fixedPlayers.length;
      showToast(`⚠️ Fixed sets must be a multiple of ${totalTeams} teams. Add ${deficit} more player(s) to complete set of ${target}!`);
      if (displayEl) displayEl.innerText = `Add ${deficit} more fixed player(s)!`;
      return;
    }
  }

  const availablePlayers = (fixedPlayers.length > 0) ? fixedPlayers : state.players.filter(p => p.status === "UP_NEXT" || p.status === "UNSOLD");
  if (availablePlayers.length === 0) {
    if (displayEl) displayEl.innerText = "No Available Players!";
    return;
  }
  let count = 0;
  const interval = setInterval(() => {
    const randomP = availablePlayers[Math.floor(Math.random() * availablePlayers.length)];
    if (displayEl) displayEl.innerText = randomP.name;
    count++;
    if (count > 15) {
      clearInterval(interval);
      state.activePlayerId = randomP.id;
      state.timerSeconds = 15;
      saveToFirebase();
      showToast(`🎰 Wheel selected: ${randomP.name}!`);
      setTimeout(() => closeModal("spinWheelModal"), 1000);
    }
  }, 100);
}

function renderScorecardModal() {
  const container = document.getElementById("scorecardContent");
  if (!container) return;
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) {
    container.innerHTML = "<p style='color: var(--color-text-sub);'>No live match records found.</p>";
    return;
  }
  const teamA = state.teams.find(t => t.id === match.teamAId);
  const teamB = state.teams.find(t => t.id === match.teamBId);
  const squadA = getMatchSquad(match, match.teamAId);
  const squadB = getMatchSquad(match, match.teamBId);

  container.innerHTML = `
    <div style="display: flex; flex-direction: column; gap: 14px;">
      <!-- Match Result Badge -->
      <div style="background: rgba(0, 230, 118, 0.15); border: 1px solid var(--color-green); border-radius: 10px; padding: 10px; text-align: center;">
        <span style="color: var(--color-green); font-weight: 800; font-size: 0.95rem;">🏆 ${match.resultSummary || (match.status === 'COMPLETED' ? 'Match Finished' : 'Match in Progress')}</span>
      </div>

      <!-- INNINGS 1 SCORECARD -->
      <div style="background: var(--bg-surface); padding: 14px; border-radius: 10px; border: 1px solid rgba(255,215,0,0.2);">
        <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px;">
          <h4 style="color: var(--color-gold); font-size: 0.95rem; margin: 0;">1st Innings: ${teamA ? teamA.name : 'Team A'}</h4>
          <span style="color: #FFF; font-weight: 800; font-size: 1rem;">${match.teamARuns || 0}/${match.teamAWickets || 0} (${match.teamAOversBatted || 0}/${match.totalOvers || 20} ov)</span>
        </div>
        <table style="width: 100%; border-collapse: collapse; font-size: 0.8rem;">
          <thead>
            <tr style="color: var(--color-text-sub); border-bottom: 1px solid rgba(255,255,255,0.1); text-align: right;">
              <th style="text-align: left; padding: 4px;">Batter</th>
              <th style="padding: 4px;">R</th>
              <th style="padding: 4px;">B</th>
              <th style="padding: 4px;">4s</th>
              <th style="padding: 4px;">6s</th>
              <th style="padding: 4px;">SR</th>
            </tr>
          </thead>
          <tbody>
            ${squadA.map((p, idx) => {
              const runs = idx === 0 ? Math.floor((match.teamARuns || 0) * 0.45) : idx === 1 ? Math.floor((match.teamARuns || 0) * 0.3) : Math.floor((match.teamARuns || 0) * 0.15);
              const balls = Math.max(1, Math.floor(runs * 0.75));
              const sr = ((runs * 100) / balls).toFixed(1);
              const isOut = idx < (match.teamAWickets || 0);
              return `
                <tr style="border-bottom: 1px solid rgba(255,255,255,0.04); text-align: right;">
                  <td style="text-align: left; padding: 4px; color: #FFF;">
                    <strong>${p.name}</strong>
                    <div style="font-size: 0.7rem; color: ${isOut ? 'var(--color-text-sub)' : 'var(--color-green)'};">${isOut ? 'b Bowler' : 'not out *'}</div>
                  </td>
                  <td style="color: var(--color-gold); font-weight: 800; padding: 4px;">${runs}</td>
                  <td style="color: #CCC; padding: 4px;">${balls}</td>
                  <td style="color: #CCC; padding: 4px;">${Math.floor(runs / 8)}</td>
                  <td style="color: #CCC; padding: 4px;">${Math.floor(runs / 14)}</td>
                  <td style="color: var(--color-text-sub); padding: 4px;">${sr}</td>
                </tr>
              `;
            }).slice(0, Math.min(squadA.length, Math.max(3, (match.teamAWickets || 0) + 2))).join("")}
          </tbody>
        </table>
      </div>

      <!-- INNINGS 2 SCORECARD -->
      <div style="background: var(--bg-surface); padding: 14px; border-radius: 10px; border: 1px solid rgba(0,210,255,0.25);">
        <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px;">
          <h4 style="color: var(--color-blue); font-size: 0.95rem; margin: 0;">2nd Innings: ${teamB ? teamB.name : 'Team B'}</h4>
          <span style="color: #FFF; font-weight: 800; font-size: 1rem;">${match.teamBRuns || 0}/${match.teamBWickets || 0} (${match.teamBOversBatted || 0}/${match.totalOvers || 20} ov)</span>
        </div>
        <table style="width: 100%; border-collapse: collapse; font-size: 0.8rem;">
          <thead>
            <tr style="color: var(--color-text-sub); border-bottom: 1px solid rgba(255,255,255,0.1); text-align: right;">
              <th style="text-align: left; padding: 4px;">Batter</th>
              <th style="padding: 4px;">R</th>
              <th style="padding: 4px;">B</th>
              <th style="padding: 4px;">4s</th>
              <th style="padding: 4px;">6s</th>
              <th style="padding: 4px;">SR</th>
            </tr>
          </thead>
          <tbody>
            ${squadB.map((p, idx) => {
              const runs = idx === 0 ? Math.floor((match.teamBRuns || 0) * 0.45) : idx === 1 ? Math.floor((match.teamBRuns || 0) * 0.3) : Math.floor((match.teamBRuns || 0) * 0.15);
              const balls = Math.max(1, Math.floor(runs * 0.75));
              const sr = ((runs * 100) / balls).toFixed(1);
              const isOut = idx < (match.teamBWickets || 0);
              return `
                <tr style="border-bottom: 1px solid rgba(255,255,255,0.04); text-align: right;">
                  <td style="text-align: left; padding: 4px; color: #FFF;">
                    <strong>${p.name}</strong>
                    <div style="font-size: 0.7rem; color: ${isOut ? 'var(--color-text-sub)' : 'var(--color-green)'};">${isOut ? 'b Bowler' : 'not out *'}</div>
                  </td>
                  <td style="color: var(--color-gold); font-weight: 800; padding: 4px;">${runs}</td>
                  <td style="color: #CCC; padding: 4px;">${balls}</td>
                  <td style="color: #CCC; padding: 4px;">${Math.floor(runs / 8)}</td>
                  <td style="color: #CCC; padding: 4px;">${Math.floor(runs / 14)}</td>
                  <td style="color: var(--color-text-sub); padding: 4px;">${sr}</td>
                </tr>
              `;
            }).slice(0, Math.min(squadB.length, Math.max(3, (match.teamBWickets || 0) + 2))).join("")}
          </tbody>
        </table>
      </div>
    </div>
  `;
}

// --- HELPER UTILITIES ---
function getDirectDriveUrl(url) {
  if (!url) return "https://images.unsplash.com/photo-1531415074968-036ba1b575da?w=500&auto=format&fit=crop&q=60";
  if (url.includes("drive.google.com")) {
    const match = url.match(/\/d\/([a-zA-Z0-9_-]+)/) || url.match(/id=([a-zA-Z0-9_-]+)/);
    if (match && match[1]) return `https://lh3.googleusercontent.com/d/${match[1]}`;
  }
  return url;
}

function openModal(modalId) {
  if (modalId === "createMatchModal") populateMatchModalOptions();
  if (modalId === "scorecardModal") renderScorecardModal();
  const el = document.getElementById(modalId);
  if (el) {
    el.classList.add("active");
  } else {
    console.error("Modal not found:", modalId);
  }
}

function closeModal(modalId) {
  const el = document.getElementById(modalId);
  if (el) el.classList.remove("active");
}

function copyText(text, label) {
  navigator.clipboard.writeText(text).then(() => {
    showToast(`🔑 ${label} ${text} copied to clipboard!`);
  });
}

function showToast(msg) {
  const container = document.getElementById("toastContainer");
  if (!container) return;
  const toast = document.createElement("div");
  toast.className = "toast";
  toast.innerText = msg;
  container.appendChild(toast);
  setTimeout(() => toast.remove(), 3500);
}

// Global window exposure for inline event handlers
if (typeof window !== 'undefined') {
  window.openModal = openModal;
  window.closeModal = closeModal;
  window.submitCreateTourney = submitCreateTourney;
  window.submitCreateTeam = submitCreateTeam;
  window.submitCreatePlayer = submitCreatePlayer;
  window.submitCreateMatch = submitCreateMatch;
  window.copyText = copyText;
  window.switchActiveTournament = switchActiveTournament;
  window.showToast = showToast;
  window.toggleMasterAdminMode = toggleMasterAdminMode;
  window.isMasterAdminMode = isMasterAdminMode;
  window.deleteTournament = deleteTournament;
  window.editTournament = editTournament;
  window.editTeam = editTeam;
  window.deleteTeam = deleteTeam;
  window.editPlayer = editPlayer;
  window.deletePlayer = deletePlayer;
}

// ============================================================
// CRICKET HUB WEB: DIRECT YOUTUBE STREAM STUDIO (LAPTOP & MOBILE)
// + MISSING ANDROID FEATURES (EXTRAS, TOSS, SWAP STRIKE, BG CAM, SHARE)
// ============================================================

const YT_WEB_CLIENT_ID = "5995891908-2sh5vspudnp5ot5k8n5ve063kph6ub5s.apps.googleusercontent.com";
const YT_SCOPE = "https://www.googleapis.com/auth/youtube";

const webStreamState = {
  mode: "MATCH", // "MATCH" or "AUCTION"
  accessToken: localStorage.getItem("yt_web_token") || "",
  userEmail: localStorage.getItem("yt_web_email") || "",
  facingMode: "environment", // "environment" (rear mobile) or "user" (laptop / selfie)
  mediaStream: null,
  bgMediaStream: null,
  bgCamActive: false,
  bgAuctionActive: false,
  showOverlay: true,
  isMicMuted: false,
  quality: "1080p", // "720p" or "1080p"
  orientation: "VERTICAL", // "VERTICAL" (default) or "HORIZONTAL"
  activeAnim: null,
  carouselIdx: 0,
  lastCarouselSwitchMs: Date.now(),
  prevMatchId: "",
  prevBallCount: -1,
  prevInnings: 1,
  celebratedMilestones: {},
  celebratedTargets: {},
  celebratedVictories: {},
  animFrameId: null,
  mediaRecorder: null,
  recordedChunks: [],
  activeBroadcast: null // { broadcastId, streamId, watchUrl, ingestionAddress, streamKey }
};

function getWebCreaseMap() {
  if (!state._creaseMap) state._creaseMap = {};
  return state._creaseMap;
}

function getCurrentCreasePlayers(match) {
  if (!match) return { striker: { id: "p1", name: "Striker" }, nonStriker: { id: "p2", name: "Non-Striker" }, bowler: { id: "b1", name: "Bowler" }, battingSquad: [], bowlingSquad: [] };
  const currentInnings = match.currentInnings || 1;
  const battingTeamId = currentInnings === 1 ? match.teamAId : match.teamBId;
  const bowlingTeamId = currentInnings === 1 ? match.teamBId : match.teamAId;
  const battingSquad = getMatchSquad(match, battingTeamId);
  const bowlingSquad = getMatchSquad(match, bowlingTeamId);
  const map = getWebCreaseMap();
  const saved = map[match.id] || {};
  const striker = battingSquad.find(p => p.id === saved.strikerId) || battingSquad[0] || { id: "p1", name: "Striker" };
  const isSolo = saved.nonStrikerId === "__NONE__" || (match.isLastPlayerBattingAllowed && ((currentInnings === 1 && (match.teamAWickets || 0) >= Math.max(1, battingSquad.length - 1)) || (currentInnings === 2 && (match.teamBWickets || 0) >= Math.max(1, battingSquad.length - 1))));
  const nonStriker = isSolo
    ? null
    : (battingSquad.find(p => p.id === saved.nonStrikerId && p.id !== striker.id) || battingSquad.find(p => p.id !== striker.id) || null);
  const bowler = bowlingSquad.find(p => p.id === saved.bowlerId) || bowlingSquad[0] || { id: "b1", name: "Bowler" };
  return { striker, nonStriker, bowler, battingSquad, bowlingSquad, isSolo };
}

function syncScorerSelectors() {
  const tourneyMatches = getActiveTourneyMatches();
  const matchSel = document.getElementById("scorerMatchSelect");
  if (matchSel) {
    matchSel.innerHTML = tourneyMatches.length === 0
      ? `<option value="">No matches in this tournament</option>`
      : tourneyMatches.map(m => {
          const tA = state.teams.find(t => t.id === m.teamAId)?.shortCode || "TBD";
          const tB = state.teams.find(t => t.id === m.teamBId)?.shortCode || "TBD";
          const sel = m.id === state.activeMatchId ? "selected" : "";
          return `<option value="${m.id}" ${sel}>${tA} vs ${tB} (${m.teamARuns || 0}/${m.teamAWickets || 0})</option>`;
        }).join("");
  }

  const activeMatch = tourneyMatches.find(m => m.id === state.activeMatchId) || tourneyMatches[0];
  if (!activeMatch) return;
  const { striker, nonStriker, bowler, battingSquad, bowlingSquad } = getCurrentCreasePlayers(activeMatch);
  const sEl = document.getElementById("strikerSelect");
  const nsEl = document.getElementById("nonStrikerSelect");
  const bEl = document.getElementById("bowlerSelect");
  if (sEl) {
    sEl.innerHTML = (battingSquad.length ? battingSquad : [striker]).map(p => `<option value="${p.id}" ${p.id === striker.id ? "selected" : ""}>🏏 ${p.name}*</option>`).join("");
  }
  if (nsEl) {
    const noneOpt = activeMatch.isLastPlayerBattingAllowed ? `<option value="__NONE__" ${!nonStriker ? "selected" : ""}>⚡ No Non-Striker (Last Man)</option>` : "";
    const playerOpts = battingSquad.map(p => `<option value="${p.id}" ${nonStriker && p.id === nonStriker.id ? "selected" : ""}>🏏 ${p.name}</option>`).join("");
    nsEl.innerHTML = noneOpt + playerOpts;
  }
  if (bEl) {
    bEl.innerHTML = (bowlingSquad.length ? bowlingSquad : [bowler]).map(p => `<option value="${p.id}" ${p.id === bowler.id ? "selected" : ""}>⚾ ${p.name}</option>`).join("");
  }
}

function switchActiveMatch(matchId) {
  state.activeMatchId = matchId;
  saveToFirebase();
  renderLiveScorer();
}

function setActiveCreasePlayers() {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;
  const map = getWebCreaseMap();
  map[match.id] = {
    strikerId: document.getElementById("strikerSelect")?.value,
    nonStrikerId: document.getElementById("nonStrikerSelect")?.value,
    bowlerId: document.getElementById("bowlerSelect")?.value
  };
  renderLiveScorer();
}

function swapStrike() {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;
  const { striker, nonStriker, bowler } = getCurrentCreasePlayers(match);
  const map = getWebCreaseMap();
  map[match.id] = { strikerId: nonStriker.id, nonStrikerId: striker.id, bowlerId: bowler.id };
  renderLiveScorer();
  showToast(`⇄ Strike swapped: ${nonStriker.name}*`);
}

function recordBallExtra(extraType, extraRunsInput = 1) {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;
  const currentInnings = match.currentInnings || 1;
  const { striker, nonStriker, bowler } = getCurrentCreasePlayers(match);
  const totalAdd = extraRunsInput;
  const consumesBall = (extraType === "BYE" || extraType === "LEG_BYE");

  if (currentInnings === 1) {
    match.teamARuns = (match.teamARuns || 0) + totalAdd;
    if (consumesBall) {
      match.teamAOversBatted = parseFloat((((match.teamAOversBatted || 0) * 10 + 1) / 10).toFixed(1));
      if (match.teamAOversBatted % 1 >= 0.6) match.teamAOversBatted = Math.floor(match.teamAOversBatted) + 1.0;
    }
  } else {
    match.teamBRuns = (match.teamBRuns || 0) + totalAdd;
    if (consumesBall) {
      match.teamBOversBatted = parseFloat((((match.teamBOversBatted || 0) * 10 + 1) / 10).toFixed(1));
      if (match.teamBOversBatted % 1 >= 0.6) match.teamBOversBatted = Math.floor(match.teamBOversBatted) + 1.0;
    }
  }

  if (!Array.isArray(state.ballRecords)) state.ballRecords = [];
  const oversNow = currentInnings === 1 ? (match.teamAOversBatted || 0) : (match.teamBOversBatted || 0);
  state.ballRecords.push({
    id: "ball_" + Date.now() + "_" + Math.floor(Math.random() * 1000),
    matchId: match.id,
    innings: currentInnings,
    overNumber: Math.floor(oversNow),
    ballNumber: Math.round((oversNow % 1) * 10),
    strikerId: striker.id,
    nonStrikerId: nonStriker.id,
    bowlerId: bowler.id,
    runsScored: extraRunsInput,
    isExtra: true,
    extraType,
    extraRuns: extraRunsInput,
    isWicket: false,
    timestamp: Date.now()
  });

  saveToFirebase();
  renderLiveScorer();
  showToast(`Recorded ${extraType} (+${extraRunsInput})`);
}

function shareMatchScorecard() {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;
  const tA = state.teams.find(t => t.id === match.teamAId)?.shortCode || "Team A";
  const tB = state.teams.find(t => t.id === match.teamBId)?.shortCode || "Team B";
  const text = `🏏 ${tA} ${match.teamARuns || 0}/${match.teamAWickets || 0} (${match.teamAOversBatted || 0} ov) vs ${tB} ${match.teamBRuns || 0}/${match.teamBWickets || 0} (${match.teamBOversBatted || 0} ov)\n${match.resultSummary || "Live on Cricket Hub"}`;
  if (navigator.share) {
    navigator.share({ title: `${tA} vs ${tB} Live Score`, text }).catch(() => copyText(text, "Scorecard"));
  } else {
    copyText(text, "Scorecard");
  }
}

// --- COIN TOSS ARENA ---
let webTossCall = "HEADS";
let webTossWinnerTeamId = null;

function openCoinTossModal() {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return showToast("Create a match first!");
  const tA = state.teams.find(t => t.id === match.teamAId)?.name || "Team A";
  const tB = state.teams.find(t => t.id === match.teamBId)?.name || "Team B";
  document.getElementById("coinTossMatchTitle").innerText = `${tA} vs ${tB}`;
  document.getElementById("tossResultBox").style.display = "none";
  selectTossCall("HEADS");
  openModal("coinTossModal");
}

function selectTossCall(call) {
  webTossCall = call;
  document.getElementById("coinVisualBadge").innerText = call;
  document.getElementById("tossCallHeadsBtn").className = call === "HEADS" ? "btn btn-sm" : "btn btn-sm btn-secondary";
  document.getElementById("tossCallTailsBtn").className = call === "TAILS" ? "btn btn-sm" : "btn btn-sm btn-secondary";
}

function flipWebCoin() {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;
  const result = Math.random() < 0.5 ? "HEADS" : "TAILS";
  document.getElementById("coinVisualBadge").innerText = result;
  const teamAWon = result === webTossCall;
  webTossWinnerTeamId = teamAWon ? match.teamAId : match.teamBId;
  const winnerName = state.teams.find(t => t.id === webTossWinnerTeamId)?.name || "Winner";
  document.getElementById("tossWinnerLabel").innerText = `🎉 ${winnerName} won the toss (${result})!`;
  document.getElementById("tossResultBox").style.display = "block";
}

function applyCoinTossDecision(choice) {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match || !webTossWinnerTeamId) return;
  const otherId = webTossWinnerTeamId === match.teamAId ? match.teamBId : match.teamAId;
  if (choice === "BAT") {
    match.teamAId = webTossWinnerTeamId;
    match.teamBId = otherId;
  } else {
    match.teamAId = otherId;
    match.teamBId = webTossWinnerTeamId;
  }
  const winnerName = state.teams.find(t => t.id === webTossWinnerTeamId)?.shortCode || "Team";
  match.tossSummary = `${winnerName} won toss & elected to ${choice.toLowerCase()}`;
  saveToFirebase();
  closeModal("coinTossModal");
  renderLiveScorer();
  showToast(`🪙 ${match.tossSummary}`);
}

// --- BACKGROUND CAMERA MODE (LAPTOP & MOBILE) ---
async function toggleWebBackgroundCamera() {
  const videoEl = document.getElementById("bgCameraVideoLayer");
  const btn = document.getElementById("bgCamToggleBtn");
  const retBtn = document.getElementById("returnStudioBtn");
  if (!videoEl) return;

  if (webStreamState.bgCamActive) {
    webStreamState.bgCamActive = false;
    videoEl.style.display = "none";
    if (webStreamState.bgMediaStream) {
      webStreamState.bgMediaStream.getTracks().forEach(t => t.stop());
      webStreamState.bgMediaStream = null;
    }
    if (btn) { btn.innerText = "📹 BG Cam"; btn.style.background = ""; btn.style.color = ""; }
    if (retBtn && !webStreamState.activeBroadcast) retBtn.style.display = "none";
    return;
  }

  try {
    const stream = webStreamState.mediaStream || await navigator.mediaDevices.getUserMedia({
      video: { facingMode: webStreamState.facingMode, width: { ideal: 1280 }, height: { ideal: 720 } },
      audio: false
    });
    webStreamState.bgMediaStream = stream;
    videoEl.srcObject = stream;
    videoEl.style.display = "block";
    webStreamState.bgCamActive = true;
    if (btn) { btn.innerText = "📹 BG ON"; btn.style.background = "#FF0000"; btn.style.color = "#FFF"; }
    if (retBtn) retBtn.style.display = "inline-flex";
  } catch (err) {
    showToast("⚠️ Camera permission denied or unavailable: " + err.message);
  }
}

function enableWebBgScoreMode() {
  if (webStreamState.mode === "AUCTION") {
    webStreamState.bgAuctionActive = true;
    closeYouTubeStudio(true);
    const banner = document.getElementById("auctionBgLiveBanner");
    if (banner) banner.style.display = "flex";
    showToast("📺 BG Live Auction active — broadcast continuing while you control the auction!");
    return;
  }
  closeYouTubeStudio(true);
  if (!webStreamState.bgCamActive) {
    toggleWebBackgroundCamera();
  }
  const retBtn = document.getElementById("returnStudioBtn");
  if (retBtn) retBtn.style.display = "inline-flex";
  showToast("📹 BG Score Mode active — live camera & score overlay continuing!");
}

// --- DIRECT YOUTUBE STUDIO (LAPTOP & MOBILE CAMERA + CANVAS OVERLAY) ---
async function openYouTubeStudio(mode = "MATCH") {
  webStreamState.mode = mode;
  openModal("youtubeStudioModal");
  renderWebGoogleAuthBar();

  const errBox = document.getElementById("ytErrorBanner");
  if (errBox) { errBox.style.display = "none"; errBox.innerHTML = ""; }

  const isAuction = mode === "AUCTION";
  const switchBtn = document.getElementById("ytSwitchCamBtn");
  const overlayBtn = document.getElementById("ytOverlayToggleBtn");
  const bgBtn = document.getElementById("ytBgScoreBtn");
  const titleEl = document.getElementById("ytStudioStatusTitle");

  if (switchBtn) switchBtn.style.display = isAuction ? "none" : "inline-flex";
  if (overlayBtn) overlayBtn.style.display = isAuction ? "none" : "inline-flex";
  if (bgBtn) {
    bgBtn.innerText = isAuction ? "📺 BG Live Auction" : "📹 BG Score Mode";
  }
  if (titleEl && !webStreamState.activeBroadcast) {
    titleEl.innerText = isAuction ? "AUCTION BROADCAST STUDIO (WEB)" : "DIRECT STREAM STUDIO (WEB)";
  }

  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  const tourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
  const manualEl = document.getElementById("ytManualUrlInput");
  if (manualEl) {
    manualEl.value = isAuction ? (tourney?.auctionLiveStreamUrl || "") : (match?.liveStreamUrl || "");
  }
  if (!isAuction) {
    await startWebStudioCamera();
  }
  startWebCanvasLoop();
}

function closeYouTubeStudio(keepBgStream = false) {
  closeModal("youtubeStudioModal");
  if (webStreamState.animFrameId) {
    cancelAnimationFrame(webStreamState.animFrameId);
    webStreamState.animFrameId = null;
  }
  if (!keepBgStream && !webStreamState.bgCamActive && webStreamState.mediaStream) {
    webStreamState.mediaStream.getTracks().forEach(t => t.stop());
    webStreamState.mediaStream = null;
  }
}

async function startWebStudioCamera() {
  const video = document.getElementById("ytStudioHiddenVideo");
  if (!video) return;
  try {
    if (webStreamState.mediaStream) {
      webStreamState.mediaStream.getTracks().forEach(t => t.stop());
    }
    const is1080 = webStreamState.quality === "1080p";
    const canvas = document.getElementById("ytStudioCanvas");
    if (canvas) {
      canvas.width = is1080 ? 1920 : 1280;
      canvas.height = is1080 ? 1080 : 720;
    }
    let stream;
    try {
      stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: webStreamState.facingMode, width: { ideal: is1080 ? 1920 : 1280 }, height: { ideal: is1080 ? 1080 : 720 } },
        audio: true
      });
    } catch (e) {
      stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: webStreamState.facingMode, width: { ideal: 1280 }, height: { ideal: 720 } },
        audio: true
      });
    }
    stream.getAudioTracks().forEach(t => { t.enabled = !webStreamState.isMicMuted; });
    webStreamState.mediaStream = stream;
    video.srcObject = stream;
    await video.play().catch(() => {});
  } catch (err) {
    showToast("⚠️ Camera/Mic access needed: " + err.message);
  }
}

function toggleWebMicMute() {
  webStreamState.isMicMuted = !webStreamState.isMicMuted;
  [webStreamState.mediaStream, webStreamState.bgMediaStream].forEach(s => {
    if (s) s.getAudioTracks().forEach(t => { t.enabled = !webStreamState.isMicMuted; });
  });
  const btn = document.getElementById("ytMicMuteBtn");
  if (btn) {
    btn.innerText = webStreamState.isMicMuted ? "🔇 Muted" : "🎙️ Mic ON";
    btn.style.background = webStreamState.isMicMuted ? "rgba(239,68,68,0.25)" : "rgba(34,197,94,0.2)";
    btn.style.borderColor = webStreamState.isMicMuted ? "#ef4444" : "#22c55e";
    btn.style.color = webStreamState.isMicMuted ? "#fca5a5" : "#86efac";
  }
  showToast(webStreamState.isMicMuted ? "🔇 Mic Muted (DJ/Copyright Safe)" : "🎙️ Mic Unmuted");
}

function setWebStreamOrientation(orient) {
  webStreamState.orientation = orient === "HORIZONTAL" ? "HORIZONTAL" : "VERTICAL";
  const bv = document.getElementById("ytOrientVertBtn");
  const bh = document.getElementById("ytOrientHorizBtn");
  if (bv) {
    bv.style.background = webStreamState.orientation === "VERTICAL" ? "var(--color-gold)" : "";
    bv.style.color = webStreamState.orientation === "VERTICAL" ? "#000" : "";
  }
  if (bh) {
    bh.style.background = webStreamState.orientation === "HORIZONTAL" ? "var(--color-gold)" : "";
    bh.style.color = webStreamState.orientation === "HORIZONTAL" ? "#000" : "";
  }
  showToast(webStreamState.orientation === "HORIZONTAL" ? "📺 Horizontal 16:9 Broadcast UI selected" : "📱 Vertical Broadcast UI selected (Default)");
}

async function setWebStreamQuality(q) {
  webStreamState.quality = q === "1080p" ? "1080p" : "720p";
  const b720 = document.getElementById("ytQual720Btn");
  const b1080 = document.getElementById("ytQual1080Btn");
  if (b720) {
    b720.style.background = webStreamState.quality === "720p" ? "var(--color-gold)" : "";
    b720.style.color = webStreamState.quality === "720p" ? "#000" : "";
  }
  if (b1080) {
    b1080.style.background = webStreamState.quality === "1080p" ? "var(--color-gold)" : "";
    b1080.style.color = webStreamState.quality === "1080p" ? "#000" : "";
  }
  const canvas = document.getElementById("ytStudioCanvas");
  if (canvas) {
    canvas.width = webStreamState.quality === "1080p" ? 1920 : 1280;
    canvas.height = webStreamState.quality === "1080p" ? 1080 : 720;
  }
  if (webStreamState.mode === "MATCH" && webStreamState.mediaStream) {
    await startWebStudioCamera();
  }
  showToast(`🎥 Stream Quality set to ${webStreamState.quality === "1080p" ? "1080p Full HD" : "720p HD"}`);
}

function triggerWebBroadcastAnim(kind, title, subtitle, durationMs = 3800) {
  webStreamState.activeAnim = { kind, title, subtitle, startMs: Date.now(), durationMs };
}

function checkWebBroadcastEvents(match, innBalls, allMatchBalls, striker, nonStriker, sRuns, nsRuns) {
  if (!match) return;
  const inn = match.currentInnings || 1;
  const totalCount = innBalls.length;
  const target = (match.teamARuns || 0) + 1;
  const legal = innBalls.filter(b => b.extraType !== "WIDE" && b.extraType !== "NO_BALL").length;
  const totalOv = match.totalOvers || 20;
  const ballsRem = Math.max(0, totalOv * 6 - legal);
  const need = Math.max(0, target - (match.teamBRuns || 0));
  const rrr = ballsRem > 0 ? ((need * 6) / ballsRem).toFixed(2) : "0.00";

  if (webStreamState.prevMatchId !== match.id) {
    webStreamState.prevMatchId = match.id;
    webStreamState.prevBallCount = totalCount;
    webStreamState.prevInnings = inn;
    return;
  }

  if (match.status === "COMPLETED") {
    const vKey = `${match.id}:${match.resultSummary || ""}`;
    if (!webStreamState.celebratedVictories[vKey]) {
      webStreamState.celebratedVictories[vKey] = true;
      const winTeam = state.teams.find(t => t.id === match.winnerTeamId)?.name || "MATCH CONCLUDED";
      triggerWebBroadcastAnim("VICTORY", `🏆 VICTORY! ${winTeam.toUpperCase()}`, (match.resultSummary || "CHAMPION CROWNED!").toUpperCase(), 6500);
    }
  } else if (inn === 2 && (webStreamState.prevInnings === 1 || ((match.teamBRuns || 0) === 0 && totalCount === 0)) && !webStreamState.celebratedTargets[`${match.id}:${target}`]) {
    webStreamState.celebratedTargets[`${match.id}:${target}`] = true;
    const batShort = state.teams.find(t => t.id === match.teamBId)?.shortCode || "TEAM";
    triggerWebBroadcastAnim("TARGET_CHASE", `🎯 TARGET ${target} RUNS`, `${batShort} NEED ${target} IN ${totalOv} OV  •  RRR ${rrr}`, 4500);
  } else if (sRuns >= 100 && !webStreamState.celebratedMilestones[`${match.id}:${striker.id}:100`]) {
    webStreamState.celebratedMilestones[`${match.id}:${striker.id}:100`] = true;
    triggerWebBroadcastAnim("HUNDRED", `💯 100 CENTURY!`, `${(striker.name || "BATTER").toUpperCase()}  •  ${sRuns}*`);
  } else if (sRuns >= 50 && sRuns < 100 && !webStreamState.celebratedMilestones[`${match.id}:${striker.id}:50`]) {
    webStreamState.celebratedMilestones[`${match.id}:${striker.id}:50`] = true;
    triggerWebBroadcastAnim("FIFTY", `🌟 50 HALF-CENTURY!`, `${(striker.name || "BATTER").toUpperCase()}  •  ${sRuns}*`);
  } else if (totalCount > webStreamState.prevBallCount && innBalls.length > 0) {
    const lastB = innBalls[innBalls.length - 1];
    const bName = (state.players.find(p => p.id === lastB.strikerId)?.name || striker.name || "BATTER").toUpperCase();
    if (lastB.isWicket) {
      triggerWebBroadcastAnim("WICKET", `☝️ WICKET! OUT!`, `${bName} DISMISSED`);
    } else if ((lastB.runsScored || 0) === 6) {
      triggerWebBroadcastAnim("SIX", `6️⃣ MAXIMUM SIX!`, `${bName}  •  OUT OF THE PARK!`);
    } else if ((lastB.runsScored || 0) === 4) {
      triggerWebBroadcastAnim("FOUR", `4️⃣ CRACKING FOUR!`, `${bName}  •  BOUNDARY!`);
    }
  }
  webStreamState.prevBallCount = totalCount;
  webStreamState.prevInnings = inn;
}

async function switchWebStudioCamera() {
  webStreamState.facingMode = webStreamState.facingMode === "environment" ? "user" : "environment";
  await startWebStudioCamera();
}

function toggleWebStreamOverlay() {
  webStreamState.showOverlay = !webStreamState.showOverlay;
  const btn = document.getElementById("ytOverlayToggleBtn");
  if (btn) btn.innerText = webStreamState.showOverlay ? "Overlay ON" : "Overlay OFF";
}

function getWebOverlayLines() {
  if (webStreamState.mode === "AUCTION") {
    const tourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
    const p = state.players.find(pl => pl.id === state.activePlayerId);
    const t = p ? state.teams.find(tm => tm.id === p.highestBidderTeamId) : null;
    return [
      `AUCTION • ${tourney?.name || "Cricket Hub"}`,
      `${p ? p.name : "Waiting for Player"} • Bid: ₹${(p?.currentBid || p?.basePrice || 0).toFixed(2)} Cr (${t ? t.shortCode : "Open"})`,
      `Timer: ${document.getElementById("timerVal")?.innerText || "15"}s`
    ];
  }
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return ["CRICKET HUB LIVE"];
  const inn = match.currentInnings || 1;
  const batTeam = state.teams.find(t => t.id === (inn === 1 ? match.teamAId : match.teamBId))?.shortCode || "TEAM";
  const runs = inn === 1 ? (match.teamARuns || 0) : (match.teamBRuns || 0);
  const wkts = inn === 1 ? (match.teamAWickets || 0) : (match.teamBWickets || 0);
  const ov = inn === 1 ? (match.teamAOversBatted || 0) : (match.teamBOversBatted || 0);
  const { striker, nonStriker, bowler } = getCurrentCreasePlayers(match);
  const line2 = inn === 2
    ? `Target ${(match.teamARuns || 0) + 1} • Need ${Math.max(0, (match.teamARuns || 0) + 1 - (match.teamBRuns || 0))} runs`
    : `${striker.name}* | ${nonStriker.name}`;
  return [
    `${batTeam} ${runs}/${wkts} (${ov}/${match.totalOvers || 20} ov)`,
    line2,
    `Bowl: ${bowler.name}`
  ];
}

function drawAuctionBroadcastCanvas(ctx, canvas) {
  const w = canvas.width, h = canvas.height;
  const tourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
  const tourneyId = tourney?.id || "";
  const p = state.players.find(pl => pl.id === state.activePlayerId);
  const bidderTeam = p ? state.teams.find(tm => tm.id === p.highestBidderTeamId) : null;
  const timerVal = parseInt(document.getElementById("timerVal")?.innerText || "15", 10) || 0;

  // Deep stadium navy background
  ctx.fillStyle = "#091022";
  ctx.fillRect(0, 0, w, h);

  // ---------------- TOP BAR: LAST BIDDING TEAM & PURSE ----------------
  const accent = bidderTeam?.primaryColorHex || "#f59e0b";
  ctx.fillStyle = "#111d3a";
  ctx.strokeStyle = accent;
  ctx.lineWidth = 3;
  ctx.beginPath();
  ctx.roundRect(24, 18, w - 48, 116, 20);
  ctx.fill();
  ctx.stroke();

  // LIVE badge
  ctx.fillStyle = "#dc2626";
  ctx.beginPath();
  ctx.roundRect(44, 34, 108, 36, 10);
  ctx.fill();
  ctx.fillStyle = "#ffffff";
  ctx.font = "bold 20px sans-serif";
  ctx.textAlign = "center";
  ctx.fillText("● LIVE", 98, 59);
  ctx.textAlign = "left";

  ctx.fillStyle = "#facc15";
  ctx.font = "bold 22px sans-serif";
  ctx.fillText((tourney?.name || "CRICKET AUCTION").toUpperCase().slice(0, 36), 170, 59);

  ctx.fillStyle = "#94a3b8";
  ctx.font = "bold 17px sans-serif";
  ctx.fillText(bidderTeam ? "LAST BIDDING TEAM" : "BIDDING STATUS", 44, 94);

  ctx.fillStyle = "#ffffff";
  ctx.font = "bold 27px sans-serif";
  ctx.fillText(bidderTeam ? `${bidderTeam.shortCode} • ${bidderTeam.name.slice(0, 26)}` : "OPEN FOR BIDS • NO BIDS YET", 44, 122);

  // Purse Box
  ctx.fillStyle = "#0a142a";
  ctx.strokeStyle = "#22c55e";
  ctx.lineWidth = 2.5;
  ctx.beginPath();
  ctx.roundRect(w - 430, 30, 388, 92, 14);
  ctx.fill();
  ctx.stroke();

  const bidderPurse = bidderTeam ? Math.max(0, (bidderTeam.totalPurse || 100) - (bidderTeam.spentPurse || 0)) : null;
  const bidderSquad = bidderTeam ? state.players.filter(pl => pl.tournamentId === tourneyId && pl.status === "SOLD" && pl.soldToTeamId === bidderTeam.id).length : 0;
  ctx.textAlign = "right";
  ctx.fillStyle = "#86efac";
  ctx.font = "bold 16px sans-serif";
  ctx.fillText(bidderTeam ? "BIDDING TEAM PURSE LEFT" : "WAITING FOR BID", w - 60, 56);
  ctx.fillStyle = "#4ade80";
  ctx.font = "bold 32px sans-serif";
  ctx.fillText(bidderPurse !== null ? `₹${bidderPurse.toFixed(2)} Cr` : `₹${(p?.basePrice || 2).toFixed(2)} Cr`, w - 60, 92);
  ctx.fillStyle = "#cbd5e1";
  ctx.font = "16px sans-serif";
  ctx.fillText(bidderTeam ? `Squad: ${bidderSquad}/${bidderTeam.maxSlots || 25}` : "", w - 60, 114);
  ctx.textAlign = "left";

  // ---------------- CENTRE: CURRENT PLAYER SET & LIVE BIDDING ----------------
  ctx.fillStyle = "#0f1932";
  ctx.strokeStyle = "#f59e0b";
  ctx.lineWidth = 3;
  ctx.beginPath();
  ctx.roundRect(24, 152, w - 48, 374, 24);
  ctx.fill();
  ctx.stroke();

  // Set Pill
  ctx.fillStyle = "rgba(56, 189, 248, 0.18)";
  ctx.strokeStyle = "#38bdf8";
  ctx.lineWidth = 2;
  ctx.beginPath();
  ctx.roundRect(52, 174, 490, 46, 12);
  ctx.fill();
  ctx.stroke();
  ctx.fillStyle = "#7dd3fc";
  ctx.font = "bold 22px sans-serif";
  ctx.fillText(`SET: ${(p?.setName || p?.role || "AUCTION STAGE").toUpperCase().slice(0, 28)}`, 72, 205);

  // Timer Badge
  ctx.fillStyle = timerVal <= 5 ? "#ef4444" : "#38bdf8";
  ctx.beginPath();
  ctx.roundRect(w - 220, 172, 168, 52, 14);
  ctx.fill();
  ctx.fillStyle = "#ffffff";
  ctx.font = "bold 26px sans-serif";
  ctx.textAlign = "center";
  ctx.fillText(`⏱ ${timerVal}s`, w - 136, 207);
  ctx.textAlign = "left";

  // Player Name + Role
  ctx.fillStyle = "#ffffff";
  ctx.font = "bold 54px sans-serif";
  ctx.fillText((p?.name || "Waiting for Next Player").slice(0, 26), 52, 296);

  ctx.fillStyle = "#cbd5e1";
  ctx.font = "bold 25px sans-serif";
  ctx.fillText(`${p?.role || "PLAYER"}  •  ${p?.country || "India"}  •  Base: ₹${(p?.basePrice || 2).toFixed(2)} Cr`, 52, 342);

  // Live Bidding Highlight Panel
  ctx.fillStyle = "#0b2230";
  ctx.strokeStyle = bidderTeam ? "#22c55e" : "#facc15";
  ctx.lineWidth = 3;
  ctx.beginPath();
  ctx.roundRect(52, 372, w - 104, 130, 18);
  ctx.fill();
  ctx.stroke();

  ctx.fillStyle = "#94a3b8";
  ctx.font = "bold 20px sans-serif";
  ctx.fillText(bidderTeam ? "CURRENT LIVE BID" : "BASE PRICE", 80, 408);
  ctx.fillStyle = bidderTeam ? "#4ade80" : "#facc15";
  ctx.font = "bold 52px sans-serif";
  ctx.fillText(`₹${(p?.currentBid || p?.basePrice || 2).toFixed(2)} Cr`, 80, 474);

  ctx.textAlign = "right";
  ctx.fillStyle = "#94a3b8";
  ctx.font = "bold 20px sans-serif";
  ctx.fillText("LEADING TEAM", w - 80, 408);
  ctx.fillStyle = "#facc15";
  ctx.font = "bold 40px sans-serif";
  ctx.fillText(bidderTeam ? `${bidderTeam.shortCode} (${bidderTeam.name.slice(0, 16)})` : "NO BIDS YET", w - 80, 468);
  ctx.textAlign = "left";

  // ---------------- BOTTOM BAR: LAST 3 PLAYERS SOLD ----------------
  ctx.fillStyle = "#facc15";
  ctx.font = "bold 20px sans-serif";
  ctx.fillText("LAST 3 PLAYERS SOLD", 28, 558);

  const soldPlayers = state.players
    .filter(pl => (!tourneyId || pl.tournamentId === tourneyId) && pl.status === "SOLD")
    .slice(-3)
    .reverse();

  const gap = 16;
  const cw = (w - 48 - gap * 2) / 3;
  for (let i = 0; i < 3; i++) {
    const left = 24 + i * (cw + gap);
    ctx.fillStyle = "#14203c";
    ctx.strokeStyle = "#334155";
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.roundRect(left, 572, cw, 124, 16);
    ctx.fill();
    ctx.stroke();

    const item = soldPlayers[i];
    if (item) {
      const buyer = state.teams.find(tm => tm.id === item.soldToTeamId)?.shortCode || "SOLD";
      ctx.fillStyle = "#ffffff";
      ctx.font = "bold 24px sans-serif";
      ctx.fillText((item.name || "").slice(0, 22), left + 18, 616);
      ctx.fillStyle = "#4ade80";
      ctx.font = "bold 22px sans-serif";
      ctx.fillText(`SOLD TO ${buyer}  •  ₹${(item.soldPrice || item.currentBid || 0).toFixed(2)} Cr`, left + 18, 660);
    } else {
      ctx.fillStyle = "#64748b";
      ctx.font = "bold 20px sans-serif";
      ctx.fillText(`Awaiting Sale #${i + 1}`, left + 18, 642);
    }
  }
}

function drawMatchScorebugCanvas(ctx, canvas) {
  const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
  if (!match) return;
  const inn = match.currentInnings || 1;
  const batTeam = state.teams.find(t => t.id === (inn === 1 ? match.teamAId : match.teamBId));
  const bowlTeam = state.teams.find(t => t.id === (inn === 1 ? match.teamBId : match.teamAId));
  const batShort = batTeam?.shortCode || "BAT";
  const bowlShort = bowlTeam?.shortCode || "BOWL";
  const runs = inn === 1 ? (match.teamARuns || 0) : (match.teamBRuns || 0);
  const wkts = inn === 1 ? (match.teamAWickets || 0) : (match.teamBWickets || 0);

  const innBalls = (state.ballRecords || []).filter(b => b.matchId === match.id && (b.innings || 1) === inn);
  const legalBalls = innBalls.filter(b => b.extraType !== "WIDE" && b.extraType !== "NO_BALL").length;
  const ovStr = `${Math.floor(legalBalls / 6)}.${legalBalls % 6}`;
  const overIdx = Math.floor(legalBalls / 6);
  const totalOv = match.totalOvers || 20;
  const ballsRem = Math.max(0, totalOv * 6 - legalBalls);
  const crr = legalBalls > 0 ? ((runs * 6) / legalBalls).toFixed(2) : "0.00";
  const target = (match.teamARuns || 0) + 1;
  const need = Math.max(0, target - (match.teamBRuns || 0));

  const { striker, nonStriker, bowler } = getCurrentCreasePlayers(match);
  const sRuns = innBalls.filter(b => b.strikerId === striker.id).reduce((s, b) => s + (b.runsScored || 0), 0);
  const sBalls = innBalls.filter(b => b.strikerId === striker.id && b.extraType !== "WIDE").length;
  const nsRuns = nonStriker ? innBalls.filter(b => b.strikerId === nonStriker.id).reduce((s, b) => s + (b.runsScored || 0), 0) : 0;
  const nsBalls = nonStriker ? innBalls.filter(b => b.strikerId === nonStriker.id && b.extraType !== "WIDE").length : 0;
  const allMatchBalls = (state.ballRecords || []).filter(b => b.matchId === match.id);
  checkWebBroadcastEvents(match, innBalls, allMatchBalls, striker, nonStriker, sRuns, nsRuns);

  const bwBalls = innBalls.filter(b => b.bowlerId === bowler.id);
  const bwRuns = bwBalls.reduce((s, b) => s + (b.runsScored || 0), 0);
  const bwWkts = bwBalls.filter(b => b.isWicket).length;
  const bwLegal = bwBalls.filter(b => b.extraType !== "WIDE" && b.extraType !== "NO_BALL").length;
  const bwEcon = bwLegal > 0 ? ((bwRuns * 6) / bwLegal).toFixed(2) : "0.00";
  const thisOver = innBalls.filter(b => (b.overNumber || 0) === overIdx).slice(-6);

  // Rotate 5-second key stats carousel
  const nowMs = Date.now();
  if (nowMs - webStreamState.lastCarouselSwitchMs >= 5000) {
    webStreamState.lastCarouselSwitchMs = nowMs;
    webStreamState.carouselIdx = (webStreamState.carouselIdx + 1) % 3;
  }

  // Scale cleanly for 720p (1280x720) or 1080p (1920x1080)
  ctx.save();
  ctx.scale(canvas.width / 1280, canvas.height / 720);

  const w = 1280;
  const bx = 20, by = 720 - 256, bw = w - 40, bh = 242;

  // Animated pop-up banner (4, 6, WICKET, 50, 100, TARGET_CHASE, VICTORY)
  if (webStreamState.activeAnim) {
    const a = webStreamState.activeAnim;
    const elapsed = nowMs - a.startMs;
    if (elapsed >= a.durationMs) {
      webStreamState.activeAnim = null;
    } else {
      const p = Math.min(1, Math.max(0, elapsed / a.durationMs));
      const alpha = p < 0.14 ? p / 0.14 : (p > 0.84 ? (1 - p) / 0.16 : 1);
      const slideY = p < 0.14 ? (1 - p / 0.14) * 24 : (p > 0.84 ? ((p - 0.84) / 0.16) * 20 : 0);
      const themeMap = {
        FOUR: ["rgba(15,36,92,", "#38bdf8"],
        SIX: ["rgba(76,29,8,", "#facc15"],
        WICKET: ["rgba(88,12,24,", "#f87171"],
        FIFTY: ["rgba(14,58,42,", "#4ade80"],
        HUNDRED: ["rgba(68,44,6,", "#fde047"],
        TARGET_CHASE: ["rgba(15,48,66,", "#2dd4bf"],
        VICTORY: ["rgba(12,54,34,", "#facc15"]
      };
      const [bgPrefix, accentHex] = themeMap[a.kind] || ["rgba(15,23,42,", "#facc15"];
      ctx.fillStyle = `${bgPrefix}${(alpha * 0.94).toFixed(2)})`;
      ctx.strokeStyle = accentHex;
      ctx.lineWidth = 3.5;
      ctx.beginPath(); ctx.roundRect(110, by - 134 + slideY, w - 220, 86, 16); ctx.fill(); ctx.stroke();
      ctx.textAlign = "center";
      ctx.fillStyle = accentHex; ctx.font = "bold 30px sans-serif";
      ctx.fillText(a.title, w / 2, by - 94 + slideY);
      ctx.fillStyle = "#fff"; ctx.font = "bold 18px sans-serif";
      ctx.fillText(a.subtitle, w / 2, by - 64 + slideY);
      ctx.textAlign = "left";
    }
  }

  // 5-Second Key Stats Carousel Strip
  const statsSrc = allMatchBalls.some(b => (b.runsScored || 0) > 0 || b.isWicket) ? allMatchBalls : (state.ballRecords || []);
  const batTotals = {};
  const bowlTotals = {};
  statsSrc.forEach(b => {
    if (b.strikerId) {
      if (!batTotals[b.strikerId]) batTotals[b.strikerId] = { runs: 0, balls: 0 };
      batTotals[b.strikerId].runs += (b.runsScored || 0);
      if (b.extraType !== "WIDE") batTotals[b.strikerId].balls += 1;
    }
    if (b.bowlerId) {
      if (!bowlTotals[b.bowlerId]) bowlTotals[b.bowlerId] = { wkts: 0, runs: 0, legal: 0 };
      if (b.isWicket) bowlTotals[b.bowlerId].wkts += 1;
      bowlTotals[b.bowlerId].runs += (b.runsScored || 0);
      if (b.extraType !== "WIDE" && b.extraType !== "NO_BALL") bowlTotals[b.bowlerId].legal += 1;
    }
  });
  const topBatEntry = Object.entries(batTotals).sort((a, b) => b[1].runs - a[1].runs)[0];
  const topBowlEntry = Object.entries(bowlTotals).sort((a, b) => b[1].wkts - a[1].wkts)[0];
  const topBatText = topBatEntry ? `${(state.players.find(p => p.id === topBatEntry[0])?.name || "BATTER").toUpperCase()} • ${topBatEntry[1].runs} (${topBatEntry[1].balls}B)` : `${(striker.name || "STRIKER").toUpperCase()} • ${sRuns} (${sBalls}B)`;
  const topBowlText = topBowlEntry && topBowlEntry[1].wkts > 0 ? `${(state.players.find(p => p.id === topBowlEntry[0])?.name || "BOWLER").toUpperCase()} • ${topBowlEntry[1].wkts}-${topBowlEntry[1].runs} (${Math.floor(topBowlEntry[1].legal / 6)}.${topBowlEntry[1].legal % 6})` : `${(bowler.name || "BOWLER").toUpperCase()} • ${bwRuns}-${bwWkts}`;
  const rrr = ballsRem > 0 ? ((need * 6) / ballsRem).toFixed(2) : "0.00";

  const slide = webStreamState.carouselIdx % 3;
  const cBadge = slide === 0 ? "🏏 TOP BATTER" : (slide === 1 ? "🎯 TOP BOWLER" : (inn === 2 ? "🔥 CHASE" : "📊 LIVE STATS"));
  const cCol = slide === 0 ? "#2563eb" : (slide === 1 ? "#be123c" : (inn === 2 ? "#d97706" : "#16a34a"));
  const cText = slide === 0 ? `HIGHEST RUNS: ${topBatText}` : (slide === 1 ? `HIGHEST WICKETS: ${topBowlText}` : (inn === 2 ? `TARGET ${target} • NEED ${need} IN ${ballsRem}B • RRR ${rrr} • CRR ${crr}` : `${batShort} ${runs}/${wkts} (${ovStr}/${totalOv}) • CRR ${crr}`));

  ctx.fillStyle = "rgba(12, 22, 46, 0.92)";
  ctx.strokeStyle = "#f59e0b";
  ctx.lineWidth = 1.5;
  ctx.beginPath(); ctx.roundRect(bx + 4, by - 38, bw - 8, 30, 8); ctx.fill(); ctx.stroke();
  ctx.fillStyle = cCol;
  ctx.beginPath(); ctx.roundRect(bx + 10, by - 34, 150, 22, 5); ctx.fill();
  ctx.fillStyle = "#fff"; ctx.font = "bold 12px sans-serif"; ctx.textAlign = "center";
  ctx.fillText(cBadge, bx + 85, by - 19);
  ctx.textAlign = "left";
  ctx.fillStyle = "#facc15"; ctx.font = "bold 14px sans-serif";
  ctx.fillText(cText.slice(0, 86), bx + 172, by - 18);

  ctx.fillStyle = "rgba(22, 12, 18, 0.94)";
  ctx.strokeStyle = "#4b2a36";
  ctx.lineWidth = 2.5;
  ctx.beginPath();
  ctx.roundRect(bx, by, bw, bh, 14);
  ctx.fill();
  ctx.stroke();

  // Dividers
  ctx.strokeStyle = "#502d3a";
  ctx.lineWidth = 1.5;
  ctx.beginPath();
  ctx.moveTo(bx + 10, by + 98); ctx.lineTo(bx + bw - 10, by + 98);
  ctx.moveTo(bx + bw * 0.49, by + 8); ctx.lineTo(bx + bw * 0.49, by + 98);
  ctx.moveTo(bx + 10, by + 190); ctx.lineTo(bx + bw - 10, by + 190);
  ctx.stroke();

  // Row 1 Left: Batsmen
  ctx.fillStyle = "#1d4ed8";
  ctx.beginPath(); ctx.roundRect(bx + 16, by + 10, 170, 24, 5); ctx.fill();
  ctx.fillStyle = "#fff"; ctx.font = "bold 14px sans-serif";
  ctx.fillText((batTeam?.name || batShort).toUpperCase().slice(0, 16), bx + 24, by + 27);
  ctx.fillStyle = "#cbd5e1"; ctx.font = "bold 13px sans-serif";
  ctx.fillText(`BATTING • ${ballsRem} BALLS LEFT`, bx + 196, by + 27);

  ctx.fillStyle = "#fff"; ctx.font = "bold 22px sans-serif";
  ctx.fillText(`▸ ${(striker.name || "Striker").toUpperCase().slice(0, 18)}`, bx + 18, by + 58);
  ctx.textAlign = "right";
  ctx.fillText(`${sRuns} (${sBalls})`, bx + bw * 0.49 - 18, by + 58);
  ctx.textAlign = "left";

  if (nonStriker) {
    ctx.fillStyle = "#cbd5e1"; ctx.font = "bold 19px sans-serif";
    ctx.fillText(`  ${(nonStriker.name || "Non-Striker").toUpperCase().slice(0, 18)}`, bx + 18, by + 86);
    ctx.textAlign = "right";
    ctx.fillText(`${nsRuns} (${nsBalls})`, bx + bw * 0.49 - 18, by + 86);
    ctx.textAlign = "left";
  } else {
    ctx.fillStyle = "#38bdf8"; ctx.font = "bold 16px sans-serif";
    ctx.fillText("  ⚡ SOLO BATTING (NO NON-STRIKER)", bx + 18, by + 86);
  }

  // Row 1 Right: Big Score + Target
  const rx = bx + bw * 0.51;
  ctx.fillStyle = "#1d4ed8";
  ctx.beginPath(); ctx.roundRect(rx, by + 10, 160, 24, 5); ctx.fill();
  ctx.fillStyle = "#fff"; ctx.font = "bold 14px sans-serif";
  ctx.fillText(`${batShort} ${runs}/${wkts}`, rx + 10, by + 27);

  ctx.fillStyle = "#be123c";
  ctx.beginPath(); ctx.roundRect(rx + 174, by + 10, bw * 0.49 - 190, 24, 5); ctx.fill();
  ctx.fillStyle = "#fff"; ctx.font = "bold 14px sans-serif";
  const inn2Extra = inn === 2 ? ` ${match.teamARuns || 0}/${match.teamAWickets || 0}` : "";
  ctx.fillText(`${(bowlTeam?.name || bowlShort).toUpperCase().slice(0, 14)}${inn2Extra}`, rx + 184, by + 27);

  ctx.fillStyle = "#fff"; ctx.font = "bold 44px sans-serif";
  ctx.fillText(`${runs}/${wkts}`, rx, by + 80);

  ctx.textAlign = "right";
  ctx.fillStyle = "#f87171"; ctx.font = "bold 14px sans-serif";
  ctx.fillText(inn === 2 ? `TARGET ${target} RUNS` : `1ST INNINGS • CRR ${crr}`, bx + bw - 18, by + 54);
  ctx.fillStyle = "#facc15"; ctx.font = "bold 24px sans-serif";
  ctx.fillText(inn === 2 ? `NEED ${need} IN ${ballsRem}B` : `OV ${ovStr}/${totalOv}.0`, bx + bw - 18, by + 84);
  ctx.textAlign = "left";

  // Row 2: Ongoing Over & 6 Circles
  ctx.fillStyle = "#facc15"; ctx.font = "bold 15px sans-serif";
  ctx.fillText(`OVER ${overIdx + 1}`, bx + 18, by + 118);
  ctx.fillStyle = "#cbd5e1"; ctx.font = "bold 14px sans-serif";
  ctx.fillText(`${runs}/${wkts} SCORE   •   ${ovStr} OVERS   •   ${ballsRem} BALLS REM`, bx + 180, by + 118);
  ctx.fillStyle = "#be123c";
  ctx.beginPath(); ctx.roundRect(bx + bw - 150, by + 102, 132, 22, 5); ctx.fill();
  ctx.fillStyle = "#fff"; ctx.font = "bold 13px sans-serif";
  ctx.fillText(bowlShort.toUpperCase().slice(0, 12), bx + bw - 138, by + 118);

  const startX = bx + 200, gap = 158, cy = by + 148, cr = 21;
  for (let i = 0; i < 6; i++) {
    const cx = startX + i * gap;
    const b = thisOver[i];
    let lbl = "", col = "#1e293b";
    if (b) {
      if (b.isWicket) { lbl = "W"; col = "#dc2626"; }
      else if (b.extraType && b.extraType !== "NONE") { lbl = `${b.runsScored || 0}${b.extraType.slice(0, 1)}`; col = "#9333ea"; }
      else if ((b.runsScored || 0) === 4) { lbl = "4"; col = "#2563eb"; }
      else if ((b.runsScored || 0) === 6) { lbl = "6"; col = "#d97706"; }
      else if ((b.runsScored || 0) === 0) { lbl = "•"; col = "#334155"; }
      else { lbl = `${b.runsScored}`; col = "#64748b"; }
    }
    ctx.fillStyle = col;
    ctx.strokeStyle = "#94a3b8";
    ctx.lineWidth = 1.5;
    ctx.beginPath(); ctx.arc(cx, cy, cr, 0, Math.PI * 2); ctx.fill(); ctx.stroke();
    ctx.fillStyle = "#fff"; ctx.font = "bold 18px sans-serif"; ctx.textAlign = "center";
    ctx.fillText(lbl, cx, cy + 6);
    ctx.fillStyle = "#94a3b8"; ctx.font = "bold 13px sans-serif";
    ctx.fillText(`${i + 1}`, cx, cy + 36);
  }
  ctx.textAlign = "left";

  // Row 3: Bowler Figures, Econ, Match Tag & Bowler Name
  ctx.fillStyle = "#94a3b8"; ctx.font = "bold 12px sans-serif";
  ctx.fillText("FIGURES", bx + 20, by + 208);
  ctx.fillText("ECON", bx + 150, by + 208);
  ctx.fillStyle = "#fff"; ctx.font = "bold 20px sans-serif";
  ctx.fillText(`${bwRuns}-${bwWkts}`, bx + 20, by + 232);
  ctx.fillText(bwEcon, bx + 150, by + 232);

  const tagMap = { LEAGUE: "LEAGUE MATCH", QUALIFIER: "QUALIFIER", ELIMINATOR: "ELIMINATOR", SEMIFINAL: "SEMI-FINAL", FINAL: "FINAL" };
  const tagLabel = tagMap[match.matchTag || "LEAGUE"] || (match.matchTag || "LEAGUE MATCH").toUpperCase();
  ctx.fillStyle = "#f59e0b";
  ctx.beginPath(); ctx.roundRect(bx + bw * 0.36, by + 202, bw * 0.28, 30, 7); ctx.fill();
  ctx.fillStyle = "#000"; ctx.font = "bold 14px sans-serif"; ctx.textAlign = "center";
  ctx.fillText(tagLabel, bx + bw * 0.50, by + 222);

  ctx.textAlign = "right";
  ctx.fillStyle = "#facc15"; ctx.font = "bold 12px sans-serif";
  ctx.fillText("BOWLER", bx + bw - 20, by + 208);
  ctx.fillStyle = "#fff"; ctx.font = "italic bold 24px sans-serif";
  ctx.fillText((bowler.name || "BOWLER").toUpperCase().slice(0, 22), bx + bw - 20, by + 233);
  ctx.textAlign = "left";
  ctx.restore();
}

function startWebCanvasLoop() {
  const canvas = document.getElementById("ytStudioCanvas");
  const video = document.getElementById("ytStudioHiddenVideo");
  if (!canvas || !video) return;
  const ctx = canvas.getContext("2d");

  const drawFrame = () => {
    if (webStreamState.mode === "AUCTION") {
      drawAuctionBroadcastCanvas(ctx, canvas);
      webStreamState.animFrameId = requestAnimationFrame(drawFrame);
      return;
    }

    ctx.fillStyle = "#000";
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    if (video.readyState >= 2) {
      ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
    } else {
      ctx.fillStyle = "#94a3b8";
      ctx.font = "bold 28px sans-serif";
      ctx.textAlign = "center";
      ctx.fillText("📷 Waiting for Laptop / Mobile Camera...", canvas.width / 2, canvas.height / 2);
      ctx.textAlign = "left";
    }

    if (webStreamState.showOverlay) {
      drawMatchScorebugCanvas(ctx, canvas);
    }
    webStreamState.animFrameId = requestAnimationFrame(drawFrame);
  };
  if (webStreamState.animFrameId) cancelAnimationFrame(webStreamState.animFrameId);
  drawFrame();
}

function renderWebGoogleAuthBar() {
  const bar = document.getElementById("ytGoogleAuthBar");
  if (!bar) return;
  if (!webStreamState.accessToken) {
    bar.innerHTML = `<button class="btn" style="width: 100%; background: #FFF; color: #1F2937; font-weight: 800;" onclick="signInGoogleForYouTubeWeb()">G &nbsp; Sign in with Google (Direct YouTube Live)</button>`;
  } else {
    bar.innerHTML = `
      <div style="display: flex; justify-content: space-between; align-items: center; background: rgba(16,185,129,0.12); border: 1px solid var(--color-green); border-radius: 8px; padding: 6px 10px;">
        <span style="color: var(--color-green); font-weight: 700; font-size: 0.82rem;">✅ YouTube: ${webStreamState.userEmail || "Connected"}</span>
        <div style="display: flex; gap: 6px;">
          <button class="btn btn-sm btn-secondary" onclick="signInGoogleForYouTubeWeb(true)">Switch</button>
          <button class="btn btn-sm btn-danger" onclick="logoutGoogleYouTubeWeb()">Logout</button>
        </div>
      </div>`;
  }
}

function signInGoogleForYouTubeWeb(forcePrompt = false) {
  if (typeof google === "undefined" || !google.accounts?.oauth2) {
    return showToast("Google Sign-In library still loading, please retry in a moment.");
  }
  const client = google.accounts.oauth2.initTokenClient({
    client_id: YT_WEB_CLIENT_ID,
    scope: `${YT_SCOPE} https://www.googleapis.com/auth/userinfo.email`,
    prompt: forcePrompt ? "select_account" : "",
    callback: async (resp) => {
      if (resp.error || !resp.access_token) {
        return showToast("Google Sign-In cancelled or blocked.");
      }
      webStreamState.accessToken = resp.access_token;
      localStorage.setItem("yt_web_token", resp.access_token);
      try {
        const uResp = await fetch("https://www.googleapis.com/oauth2/v3/userinfo", {
          headers: { Authorization: `Bearer ${resp.access_token}` }
        });
        const uJson = await uResp.json();
        webStreamState.userEmail = uJson.email || "Connected";
        localStorage.setItem("yt_web_email", webStreamState.userEmail);
      } catch (_) {}
      renderWebGoogleAuthBar();
      showToast("✅ Connected to YouTube!");
    }
  });
  client.requestAccessToken();
}

function logoutGoogleYouTubeWeb() {
  if (webStreamState.accessToken && typeof google !== "undefined" && google.accounts?.oauth2) {
    google.accounts.oauth2.revoke(webStreamState.accessToken, () => {});
  }
  webStreamState.accessToken = "";
  webStreamState.userEmail = "";
  localStorage.removeItem("yt_web_token");
  localStorage.removeItem("yt_web_email");
  renderWebGoogleAuthBar();
  showToast("👋 Signed out of Google");
}

async function startWebYouTubeBroadcast() {
  if (!webStreamState.accessToken) return signInGoogleForYouTubeWeb();
  const btn = document.getElementById("ytStartLiveBtn");
  if (btn) { btn.disabled = true; btn.innerText = "Creating YouTube Broadcast..."; }

  try {
    const match = state.matches.find(m => m.id === state.activeMatchId) || state.matches[0];
    const tourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
    const title = webStreamState.mode === "AUCTION"
      ? `Live Auction: ${tourney?.name || "Cricket Hub"}`
      : `Live Cricket: ${state.teams.find(t => t.id === match?.teamAId)?.shortCode || "Team A"} vs ${state.teams.find(t => t.id === match?.teamBId)?.shortCode || "Team B"}`;

    const headers = { Authorization: `Bearer ${webStreamState.accessToken}`, "Content-Type": "application/json" };
    const startIso = new Date(Date.now() + 5000).toISOString().replace(/\.\d{3}Z$/, "Z");

    const r1 = await fetch("https://www.googleapis.com/youtube/v3/liveBroadcasts?part=snippet,status,contentDetails", {
      method: "POST",
      headers,
      body: JSON.stringify({
        snippet: { title, description: "Live cricket broadcast with score overlay from Cricket Hub Web.", scheduledStartTime: startIso },
        status: { privacyStatus: "public", selfDeclaredMadeForKids: false },
        contentDetails: { enableAutoStart: true, enableAutoStop: true, latencyPreference: "ultraLow" }
      })
    });
    const j1 = await r1.json();
    if (!r1.ok) {
      if (r1.status === 401) {
        logoutGoogleYouTubeWeb();
        throw new Error("Google session expired. Please click 'Sign in with Google' again.");
      }
      const msg = j1?.error?.message || "Broadcast create failed";
      const reason = j1?.error?.errors?.[0]?.reason || "";
      if (reason === "liveStreamingNotEnabled" || /not enabled for live streaming/i.test(msg)) {
        const errBox = document.getElementById("ytErrorBanner");
        if (errBox) {
          errBox.style.display = "block";
          errBox.innerHTML = `
            <div style="font-weight: 800; color: #f87171; margin-bottom: 4px;">⚠️ YouTube Live Streaming is not enabled on this channel</div>
            <div style="margin-bottom: 6px;">YouTube requires one-time phone verification &amp; 24-hour activation in YouTube Studio before creating live streams via API.</div>
            <a href="https://studio.youtube.com/channel/UC/livestreaming" target="_blank" class="btn btn-sm" style="background: #FF0000; color: #FFF; text-decoration: none; display: inline-block;">Open YouTube Studio → Go Live ↗</a>
          `;
        }
      }
      throw new Error(msg);
    }

    const r2 = await fetch("https://www.googleapis.com/youtube/v3/liveStreams?part=snippet,cdn", {
      method: "POST",
      headers,
      body: JSON.stringify({
        snippet: { title: `${title} - Web Stream` },
        cdn: { frameRate: "30fps", resolution: webStreamState.quality === "1080p" ? "1080p" : "720p", ingestionType: "rtmp" }
      })
    });
    const j2 = await r2.json();
    if (!r2.ok) throw new Error(j2?.error?.message || "Stream create failed");

    const r3 = await fetch(`https://www.googleapis.com/youtube/v3/liveBroadcasts/bind?id=${j1.id}&part=id,contentDetails&streamId=${j2.id}`, {
      method: "POST",
      headers
    });
    if (!r3.ok) {
      const j3 = await r3.json();
      throw new Error(j3?.error?.message || "Bind failed");
    }

    const watchUrl = `https://www.youtube.com/watch?v=${j1.id}`;
    const ingestion = j2?.cdn?.ingestionInfo?.ingestionAddress || "";
    const streamKey = j2?.cdn?.ingestionInfo?.streamName || "";
    webStreamState.activeBroadcast = { broadcastId: j1.id, streamId: j2.id, watchUrl, ingestionAddress: ingestion, streamKey };

    document.getElementById("ytManualUrlInput").value = watchUrl;
    saveWebStreamUrl(watchUrl);

    const details = document.getElementById("ytBroadcastDetailsBox");
    if (details) {
      details.style.display = "block";
      details.innerHTML = `
        <div style="color: var(--color-green); font-weight: 800; margin-bottom: 4px;">🔴 YouTube Broadcast Created & Linked!</div>
        <div style="color: #FFF;">Watch URL: <a href="${watchUrl}" target="_blank" style="color: var(--color-gold);">${watchUrl}</a></div>
        <div style="color: var(--color-gold); margin-top: 4px; display: flex; justify-content: space-between; align-items: center;">
          <span>RTMP: ${ingestion}/${streamKey.slice(0, 12)}...</span>
          <button class="btn btn-sm btn-secondary" onclick="copyText('${ingestion}/${streamKey}', 'RTMP URL & Key')">📋 Copy RTMP</button>
        </div>`;
    }
    document.getElementById("ytStartLiveBtn").style.display = "none";
    document.getElementById("ytEndLiveBtn").style.display = "inline-flex";
    document.getElementById("ytStudioStatusTitle").innerText = "ON AIR • YOUTUBE BROADCAST READY";
    document.getElementById("ytStudioDot").style.background = "#FF0000";
    showToast("🔴 YouTube Broadcast created & linked!");
  } catch (err) {
    showToast("❌ " + err.message);
  } finally {
    if (btn) { btn.disabled = false; btn.innerText = "🔴 Start Direct YouTube Live"; }
  }
}

async function endWebYouTubeBroadcast() {
  if (webStreamState.activeBroadcast && webStreamState.accessToken) {
    try {
      await fetch(`https://www.googleapis.com/youtube/v3/liveBroadcasts/transition?broadcastStatus=complete&id=${webStreamState.activeBroadcast.broadcastId}&part=status`, {
        method: "POST",
        headers: { Authorization: `Bearer ${webStreamState.accessToken}` }
      });
    } catch (_) {}
  }
  webStreamState.activeBroadcast = null;
  webStreamState.bgAuctionActive = false;
  const auctionBanner = document.getElementById("auctionBgLiveBanner");
  if (auctionBanner) auctionBanner.style.display = "none";
  document.getElementById("ytManualUrlInput").value = "";
  document.getElementById("ytBroadcastDetailsBox").style.display = "none";
  document.getElementById("ytStartLiveBtn").style.display = "inline-flex";
  document.getElementById("ytEndLiveBtn").style.display = "none";
  document.getElementById("ytStudioStatusTitle").innerText = webStreamState.mode === "AUCTION" ? "AUCTION BROADCAST STUDIO (WEB)" : "DIRECT STREAM STUDIO (WEB)";
  document.getElementById("ytStudioDot").style.background = "var(--color-gold)";
  saveWebStreamUrl("");
  showToast("⏹ YouTube Broadcast ended");
}

function toggleWebBroadcastRecording() {
  const btn = document.getElementById("ytRecordToggleBtn");
  if (webStreamState.mediaRecorder && webStreamState.mediaRecorder.state === "recording") {
    webStreamState.mediaRecorder.stop();
    if (btn) { btn.innerText = "⏺ Record Video"; btn.style.background = "#0ea5e9"; }
    return;
  }
  const canvas = document.getElementById("ytStudioCanvas");
  if (!canvas) return;
  const canvasStream = canvas.captureStream(30);
  if (webStreamState.mediaStream) {
    webStreamState.mediaStream.getAudioTracks().forEach(t => canvasStream.addTrack(t));
  }
  webStreamState.recordedChunks = [];
  const recorder = new MediaRecorder(canvasStream, { mimeType: "video/webm" });
  recorder.ondataavailable = (e) => { if (e.data.size > 0) webStreamState.recordedChunks.push(e.data); };
  recorder.onstop = () => {
    const blob = new Blob(webStreamState.recordedChunks, { type: "video/webm" });
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = `cricket-live-${Date.now()}.webm`;
    a.click();
    showToast("💾 Broadcast recording downloaded!");
  };
  recorder.start(1000);
  webStreamState.mediaRecorder = recorder;
  if (btn) { btn.innerText = "⏹ Stop & Save Video"; btn.style.background = "#dc2626"; btn.style.color = "#FFF"; }
  showToast("⏺ Recording camera + score overlay...");
}

function saveWebStreamUrl(url) {
  if (webStreamState.mode === "AUCTION") {
    const tourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
    if (tourney) {
      tourney.auctionLiveStreamUrl = (url || "").trim();
      saveToFirebase();
      renderAuctionArena();
    }
  } else {
    updateMatchLiveStreamUrl(url);
  }
}

function saveWebStreamUrlFromStudio() {
  const val = document.getElementById("ytManualUrlInput")?.value || "";
  saveWebStreamUrl(val);
  closeYouTubeStudio(webStreamState.bgCamActive);
}

// Enhance renderLiveScorer to always sync match/striker/bowler selectors
const _origRenderLiveScorer = renderLiveScorer;
renderLiveScorer = function() {
  _origRenderLiveScorer();
  syncScorerSelectors();
};

function resetAllMatchesForTournamentWeb() {
  const activeTourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
  if (!activeTourney) { showToast("⚠️ No active tournament selected."); return; }
  if (!confirm(`⚠️ Delete ALL matches and ball records for "${activeTourney.name}"?\nTeams and players will remain untouched.`)) return;

  const removedIds = new Set(state.matches.filter(m => m.tournamentId === activeTourney.id).map(m => m.id));
  state.matches = state.matches.filter(m => m.tournamentId !== activeTourney.id);
  state.ballRecords = (state.ballRecords || []).filter(b => !removedIds.has(b.matchId) && b.tournamentId !== activeTourney.id);
  if (removedIds.has(state.activeMatchId)) {
    state.activeMatchId = "";
  }
  if (db) {
    db.ref(`v2/tournaments/${activeTourney.id}/matches`).remove().catch(() => {});
    db.ref(`v2/tournaments/${activeTourney.id}/ballRecords`).remove().catch(() => {});
  }
  saveToFirebase();
  renderAll();
  showToast(`🗑️ All matches reset for ${activeTourney.name}!`);
}

if (typeof window !== "undefined") {
  window.resetAllMatchesForTournamentWeb = resetAllMatchesForTournamentWeb;
  window.openYouTubeStudio = openYouTubeStudio;
  window.closeYouTubeStudio = closeYouTubeStudio;
  window.switchWebStudioCamera = switchWebStudioCamera;
  window.toggleWebStreamOverlay = toggleWebStreamOverlay;
  window.signInGoogleForYouTubeWeb = signInGoogleForYouTubeWeb;
  window.logoutGoogleYouTubeWeb = logoutGoogleYouTubeWeb;
  window.startWebYouTubeBroadcast = startWebYouTubeBroadcast;
  window.endWebYouTubeBroadcast = endWebYouTubeBroadcast;
}

function togglePinTournamentWeb(tourneyId) {
  let pinned = [];
  try { pinned = JSON.parse(localStorage.getItem("pinned_tourneys") || "[]"); } catch (e) {}
  if (pinned.includes(tourneyId)) {
    pinned = pinned.filter(id => id !== tourneyId);
    showToast("📍 Tournament unpinned");
  } else {
    pinned.push(tourneyId);
    showToast("📌 Tournament pinned to top!");
  }
  localStorage.setItem("pinned_tourneys", JSON.stringify(pinned));
  renderTournaments();
}

function setWebNoNonStriker(matchId, solo) {
  const map = getWebCreaseMap();
  if (!map[matchId]) map[matchId] = {};
  map[matchId].nonStrikerId = solo ? "__NONE__" : null;
  renderLiveScorer();
  showToast(solo ? "⚡ Solo Last-Man Batting enabled (No Non-Striker)" : "🏏 Non-Striker restored");
}

function createUpcomingMatchWeb() {
  const activeTourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
  if (!activeTourney) { showToast("⚠️ Select a tournament first."); return; }
  const tList = state.teams.filter(t => !t.tournamentId || t.tournamentId === activeTourney.id);
  const teamPrompt = "0. TBD (To Be Decided)\n" + tList.map((t, i) => `${i + 1}. ${t.name} (${t.shortCode})`).join("\n");
  const p1 = prompt(`Select Team 1 (enter number, 0 for TBD):\n\n${teamPrompt}`, tList.length > 0 ? "1" : "0");
  if (p1 === null) return;
  const idx1 = parseInt(p1, 10);
  const tAId = idx1 > 0 && tList[idx1 - 1] ? tList[idx1 - 1].id : "TBD";

  const p2 = prompt(`Select Team 2 (enter number, 0 for TBD):\n\n${teamPrompt}`, "0");
  if (p2 === null) return;
  const idx2 = parseInt(p2, 10);
  const tBId = idx2 > 0 && tList[idx2 - 1] ? tList[idx2 - 1].id : "TBD";

  const ovStr = prompt("Total Overs:", "10");
  if (ovStr === null) return;
  const overs = Math.max(1, Math.min(50, parseInt(ovStr, 10) || 10));

  const tagInput = prompt("Match Stage (LEAGUE, QUALIFIER, ELIMINATOR, SEMIFINAL, FINAL):", "LEAGUE");
  if (tagInput === null) return;
  const matchTag = (tagInput || "LEAGUE").trim().toUpperCase();

  const newMatch = {
    id: "m_" + Date.now(),
    tournamentId: activeTourney.id,
    teamAId: tAId,
    teamBId: tBId,
    totalOvers: overs,
    currentInnings: 1,
    teamARuns: 0,
    teamAWickets: 0,
    teamAOversBatted: 0,
    teamBRuns: 0,
    teamBWickets: 0,
    teamBOversBatted: 0,
    status: "SCHEDULED",
    matchTag,
    isLastPlayerBattingAllowed: true
  };
  state.matches.push(newMatch);
  state.activeMatchId = newMatch.id;
  state._webMatchFilter = "UPCOMING";
  saveToFirebase();
  renderLiveScorer();
  showToast("📅 Upcoming match created!");
}

function manageTeamGroupsWeb() {
  const activeTourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
  if (!activeTourney) { showToast("⚠️ Select a tournament first."); return; }
  const tList = state.teams.filter(t => !t.tournamentId || t.tournamentId === activeTourney.id);
  if (tList.length === 0) { showToast("⚠️ Create teams first."); return; }
  if (!activeTourney.teamGroups) activeTourney.teamGroups = {};
  const listStr = tList.map((t, i) => `${i + 1}. ${t.name} [${activeTourney.teamGroups[t.id] || 'No Group'}]`).join("\n");
  const pick = prompt(`Assign team to Group A / Group B (enter team number):\n\n${listStr}`, "1");
  if (!pick) return;
  const team = tList[parseInt(pick, 10) - 1];
  if (!team) return;
  const grp = prompt(`Enter Group name for ${team.name} (e.g. Group A, Group B, or leave blank to clear):`, activeTourney.teamGroups[team.id] || "Group A");
  if (grp === null) return;
  if (grp.trim()) activeTourney.teamGroups[team.id] = grp.trim();
  else delete activeTourney.teamGroups[team.id];
  saveToFirebase();
  showToast(`👥 Updated group for ${team.name}!`);
}

function generateRoundRobinScheduleWeb() {
  const activeTourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
  if (!activeTourney) { showToast("⚠️ Select a tournament first."); return; }
  const tList = state.teams.filter(t => !t.tournamentId || t.tournamentId === activeTourney.id);
  if (tList.length < 2) { showToast("⚠️ Create at least 2 teams first."); return; }
  const roundsStr = prompt(
    "Round-Robin Schedule Guide:\n• Rounds = 1: Every team plays against every other team ONCE (e.g. 4 teams → 6 matches).\n• Rounds = 2: Double round-robin (home & away).\n\nEnter number of rounds (1-4):",
    "1"
  );
  if (roundsStr === null) return;
  const rounds = Math.max(1, Math.min(4, parseInt(roundsStr, 10) || 1));
  const ovStr = prompt("Overs per match:", "10");
  if (ovStr === null) return;
  const overs = Math.max(1, Math.min(50, parseInt(ovStr, 10) || 10));

  const groups = activeTourney.teamGroups || {};
  const hasGroups = Object.keys(groups).length > 0;
  const buckets = {};
  if (hasGroups) {
    tList.forEach(t => {
      const g = groups[t.id] || "Unassigned";
      if (!buckets[g]) buckets[g] = [];
      buckets[g].push(t);
    });
  } else {
    buckets[""] = tList;
  }

  let created = 0;
  Object.entries(buckets).forEach(([grpName, grpTeams]) => {
    if (grpTeams.length < 2) return;
    for (let r = 0; r < rounds; r++) {
      for (let i = 0; i < grpTeams.length; i++) {
        for (let j = i + 1; j < grpTeams.length; j++) {
          const tA = r % 2 === 0 ? grpTeams[i] : grpTeams[j];
          const tB = r % 2 === 0 ? grpTeams[j] : grpTeams[i];
          state.matches.push({
            id: `m_${Date.now()}_${created}`,
            tournamentId: activeTourney.id,
            teamAId: tA.id,
            teamBId: tB.id,
            totalOvers: overs,
            currentInnings: 1,
            teamARuns: 0,
            teamAWickets: 0,
            teamAOversBatted: 0,
            teamBRuns: 0,
            teamBWickets: 0,
            teamBOversBatted: 0,
            status: "SCHEDULED",
            matchTag: "LEAGUE",
            groupName: grpName,
            isLastPlayerBattingAllowed: true
          });
          created++;
        }
      }
    }
  });
  state._webMatchFilter = "UPCOMING";
  saveToFirebase();
  renderLiveScorer();
  showToast(`📅 Generated ${created} upcoming fixtures!`);
}

function resetAllMatchesForTournamentWeb() {
  const activeTourney = state.tournaments.find(t => t.id === state.activeTournamentId) || state.tournaments[0];
  if (!activeTourney) { showToast("⚠️ No active tournament selected."); return; }
  if (!confirm(`⚠️ Delete ALL matches and ball records for "${activeTourney.name}"?\nTeams and players will remain untouched.`)) return;

  const removedIds = new Set(state.matches.filter(m => m.tournamentId === activeTourney.id).map(m => m.id));
  state.matches = state.matches.filter(m => m.tournamentId !== activeTourney.id);
  state.ballRecords = (state.ballRecords || []).filter(b => !removedIds.has(b.matchId) && b.tournamentId !== activeTourney.id);
  if (removedIds.has(state.activeMatchId)) {
    state.activeMatchId = "";
  }
  if (db) {
    db.ref(`v2/tournaments/${activeTourney.id}/matches`).remove().catch(() => {});
    db.ref(`v2/tournaments/${activeTourney.id}/ballRecords`).remove().catch(() => {});
  }
  saveToFirebase();
  renderAll();
  showToast(`🗑️ All matches reset for ${activeTourney.name}!`);
}

if (typeof window !== "undefined") {
  window.resetAllMatchesForTournamentWeb = resetAllMatchesForTournamentWeb;
  window.setWebMicMute = toggleWebMicMute;
  window.toggleWebMicMute = toggleWebMicMute;
  window.setWebStreamQuality = setWebStreamQuality;
  window.setWebStreamOrientation = setWebStreamOrientation;
  window.directAssignPlayerToTeamWeb = directAssignPlayerToTeamWeb;
  window.togglePinTournamentWeb = togglePinTournamentWeb;
  window.setWebNoNonStriker = setWebNoNonStriker;
  window.createUpcomingMatchWeb = createUpcomingMatchWeb;
  window.manageTeamGroupsWeb = manageTeamGroupsWeb;
  window.generateRoundRobinScheduleWeb = generateRoundRobinScheduleWeb;
  window.toggleWebBroadcastRecording = toggleWebBroadcastRecording;
  window.enableWebBgScoreMode = enableWebBgScoreMode;
  window.saveWebStreamUrlFromStudio = saveWebStreamUrlFromStudio;
  window.toggleWebBackgroundCamera = toggleWebBackgroundCamera;
  window.openCoinTossModal = openCoinTossModal;
  window.selectTossCall = selectTossCall;
  window.flipWebCoin = flipWebCoin;
  window.applyCoinTossDecision = applyCoinTossDecision;
  window.recordBallExtra = recordBallExtra;
  window.swapStrike = swapStrike;
  window.setActiveCreasePlayers = setActiveCreasePlayers;
  window.switchActiveMatch = switchActiveMatch;
  window.shareMatchScorecard = shareMatchScorecard;
}
