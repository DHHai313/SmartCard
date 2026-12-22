import { randomUUID, scryptSync, randomBytes, timingSafeEqual } from 'node:crypto';

export function demoApi() {
  const accounts = new Map();
  const sessions = new Map();
  const commands = new Map();
  const stations = [{ id: 1, name: 'Quầy 01' }, { id: 2, name: 'Quầy 02' }];
  const invoices = [
    { code: 'HD000001', patientCode: 'BN00000001', fullName: 'Nguyễn Thị Minh Anh', total: 170, status: 'UNPAID' },
    { code: 'HD000002', patientCode: 'BN00000002', fullName: 'Trần Minh Quân', total: 250, status: 'UNPAID' },
  ];
  for (const [username, role] of Object.entries({ nhanvien: 'STAFF', admin: 'ADMIN', bacsi: 'DOCTOR', benhnhan: 'PATIENT' })) {
    const salt = randomBytes(16);
    accounts.set(username, { role, salt, hash: scryptSync('Demo1234', salt, 32), mustChangePassword: role === 'PATIENT' });
  }
  function advance(c) {
    const age = Date.now() - c.updated;
    if (c.status === 'PENDING' && age >= 120000) c.status = 'EXPIRED';
    if (c.status === 'CLAIMED' && age >= 1000) c.status = 'DONE';
    const invoice = invoices.find(i => i.code === c.code);
    if (invoice.commandId === c.id) {
      invoice.status = c.status === 'DONE' ? 'PAID' : ['FAILED', 'EXPIRED'].includes(c.status) ? 'UNPAID' : 'PROCESSING';
      if (['DONE', 'FAILED', 'EXPIRED'].includes(c.status)) invoice.commandId = null;
    }
  }
  return { name: 'smartcard-demo', configureServer(server) {
    server.middlewares.use('/api', async (req, res) => {
      function reply(status, data) {
        res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
        res.end(JSON.stringify(data));
      }
      try {
        const path = req.url.split('?')[0];
        let raw = '';
        for await (const chunk of req) {
          raw += chunk;
          if (raw.length > 8192) return reply(413, { message: 'Yêu cầu quá lớn' });
        }
        const body = raw ? JSON.parse(raw) : {};
        const post = req.method === 'POST';
        if (post && path === '/auth/login') {
          const a = accounts.get(body.username);
          if (!a || !timingSafeEqual(a.hash, scryptSync(body.password, a.salt, 32))) return reply(401, { message: 'Sai tên đăng nhập hoặc mật khẩu' });
          const token = randomUUID();
          sessions.set(token, body.username);
          return reply(200, { token, username: body.username, role: a.role, mustChangePassword: a.mustChangePassword });
        }
        const username = sessions.get(req.headers.authorization?.replace(/^Bearer /, ''));
        const account = accounts.get(username);
        if (!account) return reply(401, { message: 'Phiên đăng nhập đã hết hạn' });
        if (post && path === '/auth/password') {
          if (!timingSafeEqual(account.hash, scryptSync(body.oldPassword, account.salt, 32)) || typeof body.newPassword !== 'string' || body.newPassword.length < 8 || body.oldPassword === body.newPassword)
            return reply(400, { message: 'Kiểm tra mật khẩu hiện tại và chọn mật khẩu mới khác, dài ít nhất 8 ký tự.' });
          account.hash = scryptSync(body.newPassword, account.salt, 32);
          account.mustChangePassword = false;
          for (const [key, user] of sessions) if (user === username) sessions.delete(key);
          return reply(200, {});
        }
        if (account.role !== 'STAFF' || account.mustChangePassword) return reply(403, { message: 'Bạn không có quyền thực hiện thao tác này' });
        commands.forEach(advance);
        if (!post && path === '/desk/stations') return reply(200, stations);
        if (!post && path === '/staff/invoices') return reply(200, invoices);
        if (post && path === '/staff/pay-card') {
          const row = invoices.find(i => i.code === body.code);
          if (!row || row.status !== 'UNPAID' || !stations.some(s => s.id === body.stationId)) return reply(409, { message: 'Kiểm tra lại hóa đơn và quầy' });
          const id = commands.size + 1;
          commands.set(id, { id, code: row.code, stationId: body.stationId, kind: 'PAY', status: 'PENDING', updated: Date.now() });
          row.commandId = id;
          row.status = 'PROCESSING';
          return reply(200, { commandId: id });
        }
        const c = commands.get(Number(path.split('/').at(-1)));
        if (c && !post && path === '/desk/commands/' + c.id) return reply(200, c);
        if (c && post && path === '/demo/station/' + c.id && c.status === 'PENDING' && ['accept', 'reject'].includes(body.action)) {
          c.status = body.action === 'accept' ? 'CLAIMED' : 'FAILED';
          c.updated = Date.now();
          return reply(200, {});
        }
        return reply(404, { message: 'Không tìm thấy yêu cầu' });
      } catch { return reply(400, { message: 'Dữ liệu yêu cầu không hợp lệ' }); }
    });
  } };
}
