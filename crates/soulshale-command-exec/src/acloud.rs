//! First-party browser features, compiled into the server WASM. Only a real
//! sender can invoke these. External WASM guests never get a command source.
use crate::source::{CommandSource, SourceKind};
use crate::{Env, SignedArguments, dispatch, syntax::CommandId};
use serde_json::{Value, json};
use soulshale_platform::fs;
use soulshale_protocol::text::Component;
use std::sync::Mutex;

const FILE: &str = "/plugins/acloud-data.json";
const TEMP: &str = "/plugins/acloud-data.tmp";
const LIMIT: u64 = 1_000_000_000;
const SHOP: &[(&str, u64)] = &[
    ("bread", 5),
    ("torch", 2),
    ("oak_log", 8),
    ("iron_ingot", 30),
    ("diamond", 200),
];
static LOCK: Mutex<()> = Mutex::new(());
type Result<T> = std::result::Result<T, &'static str>;

fn load() -> Result<Value> {
    let raw = match fs::metadata(FILE) {
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(json!({"users":{}})),
        Ok(m) if m.len() <= 2_097_152 => {
            fs::read(FILE).map_err(|_| "Không đọc được dữ liệu plugin.")?
        }
        _ => return Err("Kiểm tra tệp acloud-data.json (tối đa 2 MiB)."),
    };
    let db: Value = serde_json::from_slice(&raw).map_err(|_| "Dữ liệu plugin không hợp lệ.")?;
    if !db["users"].is_object()
        || !db["users"]
            .as_object()
            .unwrap()
            .values()
            .all(Value::is_object)
    {
        return Err("Danh sách tài khoản không hợp lệ.");
    }
    Ok(db)
}

fn save(db: &Value) -> Result<()> {
    let bytes = serde_json::to_vec(db).map_err(|_| "Không thể lưu dữ liệu.")?;
    if bytes.len() > 2_097_152 {
        return Err("Dữ liệu plugin vượt 2 MiB.");
    }
    fs::create_dir_all("/plugins")
        .and_then(|()| fs::write(TEMP, bytes))
        .and_then(|()| fs::rename(TEMP, FILE))
        .map_err(|_| "Không lưu được dữ liệu plugin.")
}

fn enabled(feature: &str) -> bool {
    soulshale_platform::env::var("ACLOUD_BUILTINS")
        .is_ok_and(|v| v.split(',').any(|s| s == feature))
}

// Parse only host-generated, narrowly constrained vanilla commands. This
// cannot run a plugin alias or a user-supplied command with elevated rights.
fn effect(source: &CommandSource, env: &mut Env<'_>, line: &str) -> Result<()> {
    let mut sender = source.clone();
    sender.level = 4;
    sender.silent = true;
    let parsed = env
        .global
        .systems
        .commands()
        .parse_command(line, &sender)
        .map_err(|_| "Lệnh bị tắt hoặc không hợp lệ.")?;
    if !matches!(
        parsed.command,
        CommandId::Give | CommandId::TeleportTargetsToLocation
    ) {
        return Err("Thao tác không được phép.");
    }
    match dispatch::execute(&sender, env, &parsed, &SignedArguments::new()) {
        Ok(n) if n > 0 => Ok(()),
        _ => Err("Không thực hiện được thao tác."),
    }
}

fn amount(raw: &str) -> Result<u64> {
    raw.parse::<u64>()
        .ok()
        .filter(|n| (1..=LIMIT).contains(n))
        .ok_or("Số lượng không hợp lệ.")
}

fn balance(db: &Value, id: &str) -> Result<u64> {
    let value = &db["users"][id]["coins"];
    if value.is_null() {
        return Ok(100);
    }
    value
        .as_u64()
        .filter(|n| *n <= LIMIT)
        .ok_or("Số dư không hợp lệ.")
}

fn credit(db: &mut Value, id: &str, n: u64) -> Result<()> {
    let next = balance(db, id)? + n;
    if next > LIMIT {
        return Err("Vượt giới hạn số dư.");
    }
    db["users"][id]["coins"] = json!(next);
    Ok(())
}

fn run(source: &CommandSource, env: &mut Env<'_>, words: &[&str]) -> Result<String> {
    let (me, owner) = match &source.kind {
        SourceKind::Console if source.entity.is_none() => (String::new(), true),
        SourceKind::Player { uuid, .. } if source.uuid() == Some(*uuid) => (
            format!("{uuid:032x}"),
            env.global
                .roster
                .access
                .op_level(*uuid)
                .is_some_and(|n| n >= 4),
        ),
        _ => return Err("Chỉ người chơi và bảng điều khiển được dùng lệnh này."),
    };
    let global = env.global;
    let online = |name: &str| {
        global
            .roster
            .players
            .snapshot()
            .into_iter()
            .find(|p| p.name.eq_ignore_ascii_case(name))
            .map(|p| format!("{:032x}", p.uuid.0))
            .ok_or("Người chơi cần đang trực tuyến.")
    };
    let player = || {
        if me.is_empty() {
            Err("Hãy dùng lệnh này trong game.")
        } else {
            Ok(())
        }
    };
    if let ["auth", args @ ..] = words {
        if args.is_empty() {
            let mode = if global.roster.access.whitelist_enabled() {
                "bật"
            } else {
                "tắt"
            };
            return Ok(format!(
                "Xác thực tài khoản trực tuyến · Danh sách cho phép đang {mode}."
            ));
        }
        if !owner {
            return Err("Chỉ chủ máy chủ được quản lý đăng nhập.");
        }
        let valid = |name: &str| {
            !name.is_empty()
                && name.len() <= 16
                && name
                    .bytes()
                    .all(|c| c.is_ascii_alphanumeric() || c == b'_' || c == b'.')
        };
        let command = match args {
            ["on" | "off" | "list"] => format!("whitelist {}", args[0]),
            ["add" | "remove", who] if valid(who) => format!("whitelist {} {who}", args[0]),
            _ => return Err("/ac auth on | off | list | add <tên> | remove <tên>"),
        };
        let parsed = global
            .systems
            .commands()
            .parse_command(&command, source)
            .map_err(|_| "Không thể đổi danh sách.")?;
        if !matches!(
            parsed.command,
            CommandId::WhitelistOn
                | CommandId::WhitelistOff
                | CommandId::WhitelistAdd
                | CommandId::WhitelistRemove
                | CommandId::WhitelistList
        ) {
            return Err("Lệnh quản lý bị tắt.");
        }
        dispatch::execute(source, env, &parsed, &SignedArguments::new())
            .map_err(|_| "Kiểm tra tên và trạng thái danh sách.")?;
        return Ok(String::new());
    }
    let _guard = LOCK
        .try_lock()
        .map_err(|_| "Đang xử lý giao dịch khác. Thử lại.")?;
    let mut db = load()?;
    let role = if owner {
        "owner"
    } else if enabled("permissions") {
        db["users"][&me]["role"].as_str().unwrap_or("member")
    } else {
        "member"
    };
    let admin = owner || role == "manager";
    let guest = role == "guest";
    let price = |n: u64| {
        if role == "vip" {
            (n * 9).div_ceil(10)
        } else {
            n
        }
    };
    let dim = global.world.dimensions.name_or_overworld(source.world);
    match words {
        ["role"] => Ok(format!("Nhóm của bạn: {role}")),
        ["role", name] if admin => {
            let id = online(name)?;
            Ok(format!(
                "{name}: {}",
                db["users"][&id]["role"].as_str().unwrap_or("member")
            ))
        }
        [
            "role",
            name,
            group @ ("guest" | "member" | "vip" | "manager"),
        ] if owner => {
            let id = online(name)?;
            db["users"][&id]["role"] = json!(group);
            save(&db)?;
            Ok(format!("Đã đặt {name} vào nhóm {group}."))
        }
        ["role", ..] => Err("Chủ máy chủ dùng /ac role <tên> guest|member|vip|manager"),
        ["where"] => Ok(format!(
            "{dim} · {:.1} {:.1} {:.1}",
            source.pos.x, source.pos.y, source.pos.z
        )),
        ["setspawn"] if !admin => Err("Bạn không có quyền đặt điểm xuất phát."),
        ["sethome" | "home" | "pay" | "buy", ..] if guest => Err("Nhóm guest không có quyền này."),
        [cmd @ ("sethome" | "setspawn")] => {
            player()?;
            let point = json!([dim, source.pos.x, source.pos.y, source.pos.z]);
            if *cmd == "sethome" {
                db["users"][&me]["home"] = point;
            } else {
                db["spawn"] = point;
            }
            save(&db)?;
            Ok("Đã lưu vị trí.".into())
        }
        [cmd @ ("home" | "spawn")] => {
            player()?;
            let p = if *cmd == "home" {
                &db["users"][&me]["home"]
            } else {
                &db["spawn"]
            };
            if p.is_null() {
                return Err("Chưa đặt vị trí. Dùng /ac sethome hoặc nhờ quản lý đặt /ac setspawn.");
            }
            if p[0].as_str() != Some(dim) {
                return Err("Hãy về đúng chiều không gian đã lưu.");
            }
            let coord = |i: usize| {
                p[i].as_f64()
                    .filter(|n| n.is_finite() && n.abs() < 30_000_000.0)
                    .ok_or("Tọa độ không hợp lệ.")
            };
            let line = format!(
                "teleport @s {:.4} {:.4} {:.4}",
                coord(1)?,
                coord(2)?,
                coord(3)?
            );
            effect(source, env, &line)?;
            Ok("Đã dịch chuyển.".into())
        }
        ["balance"] => {
            player()?;
            Ok(format!("Số dư: {} xu.", balance(&db, &me)?))
        }
        ["balance", name] if admin => Ok(format!("{name}: {} xu.", balance(&db, &online(name)?)?)),
        ["money", name, n] if admin => {
            let id = online(name)?;
            credit(&mut db, &id, amount(n)?)?;
            save(&db)?;
            Ok(format!("Đã cộng {n} xu cho {name}."))
        }
        ["pay", name, n] => {
            player()?;
            let target = online(name)?;
            if target == me {
                return Err("Không thể tự chuyển tiền.");
            }
            let amount = amount(n)?;
            let left = balance(&db, &me)?
                .checked_sub(amount)
                .ok_or("Không đủ xu.")?;
            credit(&mut db, &target, amount)?;
            db["users"][&me]["coins"] = json!(left);
            save(&db)?;
            Ok(format!("Đã chuyển {amount} xu cho {name}. Còn {left} xu."))
        }
        ["shop"] => Ok(format!(
            "{} · /ac buy <vật phẩm> [số lượng]",
            SHOP.iter()
                .map(|(item, n)| format!("{item} {} xu", price(*n)))
                .collect::<Vec<_>>()
                .join(", ")
        )),
        ["buy", item, rest @ ..] if rest.len() <= 1 => {
            player()?;
            if !enabled("economy") {
                return Err("Cần bật AcloudEconomy.");
            }
            let &(key, cost) = SHOP
                .iter()
                .find(|(key, _)| key == item)
                .ok_or("Dùng /ac shop để xem danh sách.")?;
            let count = amount(rest.first().copied().unwrap_or("1"))?;
            if count > 64 {
                return Err("Tối đa 64 vật phẩm mỗi lần.");
            }
            let before = balance(&db, &me)?;
            let left = before
                .checked_sub(price(cost) * count)
                .ok_or("Không đủ xu.")?;
            db["users"][&me]["coins"] = json!(left);
            save(&db)?;
            if let Err(e) = effect(source, env, &format!("give @s minecraft:{key} {count}")) {
                db["users"][&me]["coins"] = json!(before);
                save(&db)?;
                return Err(e);
            }
            Ok(format!("Đã mua {count} {key}. Còn {left} xu."))
        }
        _ => Err("Kiểm tra quyền và cú pháp trong mục Plugin."),
    }
}

pub fn handle(source: &CommandSource, env: &mut Env<'_>, line: &str) -> Option<i32> {
    let words: Vec<_> = line.split_whitespace().collect();
    let feature = match *words.first()? {
        "where" | "sethome" | "home" | "spawn" | "setspawn" => "essentials",
        "auth" => "auth",
        "role" => "permissions",
        "balance" | "pay" | "money" => "economy",
        "shop" | "buy" => "shop",
        _ => return None,
    };
    if !enabled(feature) {
        return None;
    }
    let result = run(source, env, &words);
    let success = result.is_ok();
    let text = result.unwrap_or_else(str::to_owned);
    if !text.is_empty() {
        source.send_system(env.global, Component::text(format!("[Acloud] {text}")));
    }
    Some(i32::from(success))
}
