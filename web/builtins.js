// These trusted features are part of the Rust WASM binary. Third-party
// modules continue to run in isolated workers with the v1 capability API.
export const catalog = [
  { id:'essentials', name:'AcloudEssentials', commands:['where','sethome','home','setspawn','spawn'],
    info:'Lưu nhà và dịch chuyển trong cùng chiều không gian. Quản lý dùng /ac setspawn để đặt điểm chung.' },
  { id:'permissions', name:'AcloudPermissions', commands:['role'],
    info:'Chủ máy chủ dùng /ac role <tên> <nhóm>. guest chỉ xem, member chơi thường, vip giảm 10% (làm tròn lên), manager tặng xu và đặt điểm chung. Không cấp OP.' },
  { id:'economy', name:'AcloudEconomy', commands:['balance','pay','money'],
    info:'Mỗi người có 100 xu ban đầu. Chuyển xu bằng /ac pay <tên> <số>. Quản lý dùng /ac money <tên> <số> để cộng xu. Người nhận cần trực tuyến.' },
  { id:'auth', name:'AcloudAuth', commands:['auth'],
    info:'Dùng tài khoản đã xác thực. Chủ máy chủ quản lý danh sách cho phép bằng /ac auth add <tên>, remove <tên>, list, on hoặc off. Tắt plugin vẫn giữ danh sách. Không nhập mật khẩu trong game.' },
  { id:'shop', name:'AcloudShop', commands:['shop','buy'],
    info:'Mua bánh mì, đuốc, gỗ sồi, sắt và kim cương bằng xu. Dùng /ac shop xem giá và /ac buy bread 2 để mua. Cần AcloudEconomy.' },
  { id:'crossplay', name:'Geyser + ViaVersion', commands:[],
    info:'Dùng cùng tên miền máy chủ. Bedrock nhập cổng 19132 và đăng nhập Xbox. Java dùng cổng 25566 qua ViaVersion. Cổng Java trực tiếp vẫn hoạt động.' },
];

export function builtinCommands(features, items = []) {
  if (features.includes('shop') && !features.includes('economy')) throw Error('Bật AcloudEconomy trước khi dùng AcloudShop.');
  const commands = catalog.filter(p=>features.includes(p.id)).flatMap(p=>p.commands);
  for (const item of items) {
    if (!item.enabled || !item.grants.includes('commands')) continue;
    const conflict = item.commands.find(cmd=>commands.includes(cmd));
    if (conflict) throw Error('Lệnh /ac ' + conflict + ' đang được sử dụng.');
  }
  return commands;
}
