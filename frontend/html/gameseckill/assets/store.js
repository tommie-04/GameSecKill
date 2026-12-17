const select = (id) => document.getElementById(id);
const campaignList = select("campaign-list");
const catalogMessage = select("catalog-message");
const retryCatalog = select("retry-catalog");
const gameFilter = select("game-filter");
const loginDialog = select("login-dialog");
const statusDialog = select("status-dialog");
const supportDialog = select("support-dialog");
const account = select("account");
const loginForm = select("login-form");
const statusForm = select("status-form");
const supportForm = select("support-form");
const notice = select("notice");
const formatDate = new Intl.DateTimeFormat("zh-CN", { dateStyle: "medium", timeStyle: "short" });
const formatMoney = new Intl.NumberFormat("zh-CN", { style: "currency", currency: "CNY", maximumFractionDigits: 2 });

let campaigns = [];
let nextDialog;
let noticeTimer;
let conversationId;
let accountSession = 0;

function updateAccount() {
  account.textContent = sessionStorage.getItem("token") ? "退出登录" : "登录";
}

function clearSession() {
  sessionStorage.removeItem("token");
  sessionStorage.removeItem("lastClaimId");
  conversationId = undefined;
  accountSession += 1;
  select("chat-log").replaceChildren();
  select("claim-id").value = "";
  updateAccount();
}

function showNotice(message) {
  clearTimeout(noticeTimer);
  notice.textContent = message;
  notice.hidden = false;
  noticeTimer = setTimeout(() => { notice.hidden = true; }, 4500);
}

async function request(path, { method = "GET", body, stream = false } = {}) {
  const headers = {};
  const token = sessionStorage.getItem("token");
  if (token) headers.authorization = token;
  if (body) headers["Content-Type"] = "application/json";
  const response = await fetch("/api" + path, {
    method,
    headers,
    body: body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(stream ? 60000 : 18000)
  });
  if (response.status === 401) {
    clearSession();
    throw new Error("登录已失效，请重新登录。");
  }
  if (response.status === 429 && !response.headers.get("Content-Type")?.includes("application/json")) {
    throw new Error("当前网络抢券请求过多，请稍后重试。");
  }
  if (stream && response.ok) return response;
  if (stream && response.status === 404) throw new Error("智能客服当前未启用。");
  if (!response.headers.get("Content-Type")?.includes("application/json")) {
    throw new Error("服务暂不可用，请稍后重试。");
  }
  const result = await response.json();
  if (!response.ok || !result.success) {
    throw new Error(result.errorMsg || "请求失败，请稍后重试。");
  }
  return result.data;
}

function showDialog(dialog) {
  if (!dialog.open) dialog.showModal();
}

function withLogin(dialog) {
  if (sessionStorage.getItem("token")) return true;
  nextDialog = dialog;
  select("login-feedback").textContent = "";
  showDialog(loginDialog);
  return false;
}

function openStatus() {
  if (!withLogin(statusDialog)) return;
  select("status-feedback").textContent = "";
  select("claim-id").value = sessionStorage.getItem("lastClaimId") || "";
  showDialog(statusDialog);
}

function openSupport() {
  if (!withLogin(supportDialog)) return;
  select("support-feedback").textContent = "";
  showDialog(supportDialog);
}

function campaignLabel(stock, start, end) {
  const now = Date.now();
  if (now < start) return "即将开始";
  if (now >= end) return "活动结束";
  if (stock === 0) return "已抢完";
  return "抢券中";
}

function updateAvailability(card) {
  const { stock, start, end } = card.dataset;
  const label = campaignLabel(Number(stock), Number(start), Number(end));
  const badge = card.querySelector(".status-badge");
  const button = card.querySelector(".claim");
  if (badge.textContent !== label) badge.textContent = label;
  if (button.dataset.submitting) return;
  const buttonLabel = label === "抢券中" ? "立即抢券" : label;
  if (button.textContent !== buttonLabel) button.textContent = buttonLabel;
  button.disabled = label !== "抢券中";
}

function renderCampaigns() {
  const chosen = gameFilter.value;
  const visible = chosen ? campaigns.filter(({ gameId }) => String(gameId) === chosen) : campaigns;
  campaignList.replaceChildren();
  catalogMessage.hidden = visible.length > 0;
  catalogMessage.textContent = "暂无限时活动。";
  for (const campaign of visible) {
    const card = select("campaign-card").content.firstElementChild.cloneNode(true);
    const write = (selector, value) => { card.querySelector(selector).textContent = value; };
    const start = new Date(campaign.beginTime);
    const end = new Date(campaign.endTime);
    card.dataset.start = start.getTime();
    card.dataset.end = end.getTime();
    card.dataset.stock = campaign.stock;
    write(".game-name", campaign.gameName);
    write(".skin-name", campaign.skinName);
    write("h3", campaign.title);
    write(".description", campaign.subTitle);
    write(".discount", formatMoney.format(campaign.discountValue / 100) + " 优惠");
    write(".stock", "余量参考 " + campaign.stock);
    write(".window", formatDate.format(start) + " — " + formatDate.format(end));
    write(".rules", campaign.rules);
    const claimButton = card.querySelector(".claim");
    claimButton.addEventListener("click", () => claimCampaign(campaign, card, claimButton));
    updateAvailability(card);
    campaignList.append(card);
  }
}

async function loadCampaigns() {
  campaignList.replaceChildren();
  catalogMessage.hidden = false;
  catalogMessage.textContent = "正在加载活动…";
  retryCatalog.hidden = true;
  try {
    campaigns = await request("/skin-campaigns");
  } catch {
    catalogMessage.textContent = "活动加载失败，请重新加载。";
    retryCatalog.hidden = false;
    return;
  }
  const games = new Map(campaigns.map(({ gameId, gameName }) => [String(gameId), gameName]));
  gameFilter.replaceChildren(new Option("全部游戏", ""), ...Array.from(games, ([id, name]) => new Option(name, id)));
  renderCampaigns();
}

async function claimCampaign(campaign, card, button) {
  if (!withLogin()) return;
  button.dataset.submitting = "true";
  button.disabled = true;
  button.textContent = "提交中…";
  let claimId;
  try {
    claimId = await request("/skin-campaigns/" + campaign.id + "/claims", { method: "POST" });
  } catch (error) {
    claimId = /领取编号：(\d+)/.exec(error.message)?.[1];
    if (!claimId) showNotice(error.message);
  } finally {
    delete button.dataset.submitting;
    updateAvailability(card);
  }
  if (claimId) {
    sessionStorage.setItem("lastClaimId", claimId);
    openStatus();
    statusForm.requestSubmit();
  }
}

statusForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  const button = statusForm.querySelector("[type=submit]");
  const feedback = select("status-feedback");
  const claimId = select("claim-id").value;
  button.disabled = true;
  feedback.textContent = "正在查询…";
  try {
    const { status } = await request("/coupon-claims/" + claimId);
    feedback.textContent = status === "ISSUED" ? "优惠券已到账。" : "暂未查到到账记录，可以稍后再查询。";
  } catch (error) {
    feedback.textContent = error.message;
  } finally {
    button.disabled = false;
  }
});

select("request-code").addEventListener("click", async (event) => {
  const phone = select("phone");
  if (!phone.reportValidity()) return;
  const button = event.currentTarget;
  const feedback = select("login-feedback");
  button.disabled = true;
  try {
    await request("/user/code?phone=" + encodeURIComponent(phone.value), { method: "POST" });
    feedback.textContent = "验证码已生成。本地演示可在应用 DEBUG 日志查看。";
  } catch (error) {
    feedback.textContent = error.message;
  } finally {
    button.disabled = false;
  }
});

loginForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  const button = loginForm.querySelector("[type=submit]");
  const feedback = select("login-feedback");
  const body = Object.fromEntries(new FormData(loginForm));
  button.disabled = true;
  try {
    const token = await request("/user/login", { method: "POST", body });
    sessionStorage.setItem("token", token);
  } catch (error) {
    feedback.textContent = error.message;
    return;
  } finally {
    button.disabled = false;
  }
  updateAccount();
  loginForm.reset();
  loginDialog.close();
  if (nextDialog === statusDialog) openStatus();
  if (nextDialog === supportDialog) openSupport();
  nextDialog = undefined;
  showNotice("登录成功。");
});

function appendMessage(text, user = false) {
  const message = document.createElement("p");
  message.className = user ? "chat-message user-message" : "chat-message";
  message.textContent = text;
  const log = select("chat-log");
  log.append(message);
  log.scrollTop = log.scrollHeight;
  return message;
}

supportForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  const field = select("support-message");
  const message = field.value.trim();
  if (!message) return;
  const button = supportForm.querySelector("[type=submit]");
  const feedback = select("support-feedback");
  const startedSession = accountSession;
  button.disabled = true;
  feedback.textContent = "客服正在回复…";
  try {
    conversationId ||= crypto.randomUUID();
    const response = await request("/support/chat", { method: "POST", body: { conversationId, message }, stream: true });
    if (startedSession !== accountSession) {
      await response.body.cancel();
      return;
    }
    appendMessage(message, true);
    field.value = "";
    const reply = appendMessage("");
    const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
    try {
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        if (startedSession !== accountSession) {
          await reader.cancel();
          break;
        }
        reply.textContent += value;
        const log = select("chat-log");
        log.scrollTop = log.scrollHeight;
      }
    } finally {
      reader.releaseLock();
    }
    feedback.textContent = "";
  } catch (error) {
    feedback.textContent = error.message;
  } finally {
    button.disabled = false;
  }
});

account.addEventListener("click", () => {
  if (sessionStorage.getItem("token")) {
    clearSession();
    showNotice("已退出登录。");
  } else {
    withLogin();
  }
});
select("status-open").addEventListener("click", openStatus);
select("support-open").addEventListener("click", openSupport);
gameFilter.addEventListener("change", renderCampaigns);
retryCatalog.addEventListener("click", loadCampaigns);
document.querySelectorAll("[data-close]").forEach((button) => {
  button.addEventListener("click", () => button.closest("dialog").close());
});

updateAccount();
loadCampaigns();
setInterval(() => campaignList.querySelectorAll(".card").forEach(updateAvailability), 1000);
