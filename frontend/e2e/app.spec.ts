import { expect, Page, test } from '@playwright/test';
import crypto from 'node:crypto';

/**
 * Bộ kiểm thử E2E độc lập dữ liệu cho cả 4 vai trò (Admin, Staff, Doctor, Patient),
 * phủ đủ 7 luồng trong docs/11-CONG-VIEC-TIEP-THEO.md mục 5 trên cả desktop và mobile.
 */

type Role = 'ADMIN' | 'STAFF' | 'DOCTOR' | 'PATIENT';

function createMockState() {
  const { publicKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
  const jwk = publicKey.export({ format: 'jwk' }) as { n: string };
  const rawMod = Buffer.from(jwk.n, 'base64url');
  const pinKey256 = Buffer.alloc(256);
  rawMod.copy(pinKey256, 256 - rawMod.length);

  return {
    pinKeyBase64: pinKey256.toString('base64'),
    lastPinCipherLen: 0,
    rejectedRequestId: 0,
    accounts: [
      { username: 'admin', fullName: 'Quản trị viên', role: 'ADMIN', active: true },
      { username: 'staff1', fullName: 'Nhân viên Quầy 1', role: 'STAFF', active: true },
      { username: 'bs.minh', fullName: 'BS. Nguyễn Minh', role: 'DOCTOR', active: true },
    ],
    patients: [
      {
        code: 'BN00000001',
        fullName: 'Nguyễn Thị Minh Anh',
        birthDate: '1999-08-15',
        gender: 'NU',
        hometown: 'Nam Định',
        insuranceNo: 'DN4012345678901',
        phone: '0912345678',
        address: '123 Nguyễn Trãi, Hà Nội',
        bloodType: 'O+',
        allergies: 'Penicillin',
        chronic: 'Viêm mũi dị ứng',
        photo: null as string | null,
        cardCode: 'HC26000001' as string | null,
        cardStatus: 'ACTIVE' as string | null,
      },
    ],
    pendingCards: [{ code: 'BN00000002', fullName: 'Trần Văn Bình', birthDate: '1995-03-20' }],
    waiting: [
      {
        id: 10,
        code: 'BN00000001',
        fullName: 'Nguyễn Thị Minh Anh',
        reason: 'Đau họng, sốt',
        time: '09:15',
        hasDraft: false,
        draftSavedAt: null as string | null,
      },
      {
        id: 11,
        code: 'BN00000002',
        fullName: 'Trần Văn Bình',
        reason: 'Khám sức khỏe định kỳ',
        time: '09:20',
        hasDraft: false,
        draftSavedAt: null as string | null,
      },
    ],
    invoiceSeq: 97,
    drafts: new Map<number, { draft: unknown; savedAt: string }>(),
    medicines: [
      { id: 1, name: 'Paracetamol 500mg', unit: 'viên', price: 1, allergyGroup: null },
      { id: 2, name: 'Amoxicillin 500mg', unit: 'viên', price: 2, allergyGroup: 'Penicillin' },
    ],
    invoices: [
      {
        code: 'HD000001',
        patientCode: 'BN00000001',
        fullName: 'Nguyễn Thị Minh Anh',
        total: 170,
        status: 'UNPAID' as 'UNPAID' | 'PROCESSING' | 'PAID',
        commandId: null as number | null,
      },
      {
        code: 'HD000002',
        patientCode: 'BN00000001',
        fullName: 'Nguyễn Thị Minh Anh',
        total: 150,
        status: 'PROCESSING' as 'UNPAID' | 'PROCESSING' | 'PAID',
        commandId: null as number | null,
      },
    ],
    commands: new Map<number, { id: number; kind: string; status: string; code: string | null; patientCode: string | null; note: string | null; polls: number }>(),
    pinRequests: [
      {
        id: 77,
        kind: 'PAY',
        amount: 170,
        code: 'HD000001',
        note: null as string | null,
        station: 'Quầy 1',
        cardCode: 'HC26000001',
        nonce: Buffer.from('000102030405060708090a0b0c0d0e0f', 'hex').toString('base64'),
        pinKey: pinKey256.toString('base64'),
        seconds: 115,
        lines: [
          { name: 'Tiền khám', quantity: 1, price: 150 },
          { name: 'Paracetamol 500mg', quantity: 20, price: 1 },
        ],
      },
    ],
    audit: [
      { id: 1, time: '21/12/2026 09:00:00', actor: 'admin', action: 'DANG_NHAP', target: null, detail: null },
    ],
  };
}

async function installApiMock(page: Page, state: ReturnType<typeof createMockState>) {
  await page.route('**/api/**', async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    const path = url.pathname.replace(/^\/api/, '');
    const method = req.method();
    const body = req.postData() ? JSON.parse(req.postData()!) : {};

    const json = (status: number, data: unknown) =>
      route.fulfill({
        status,
        contentType: 'application/json; charset=utf-8',
        body: data === undefined ? '' : JSON.stringify(data),
      });

    if (method === 'POST' && path === '/auth/login') {
      const roles: Record<string, { role: Role; mustChange: boolean }> = {
        admin: { role: 'ADMIN', mustChange: false },
        staff1: { role: 'STAFF', mustChange: false },
        'bs.minh': { role: 'DOCTOR', mustChange: false },
        'bs.moi': { role: 'DOCTOR', mustChange: true },
        BN00000001: { role: 'PATIENT', mustChange: false },
      };
      const entry = roles[body.username];
      if (!entry || body.password !== 'Pass12345') {
        return json(401, { message: 'Sai tên đăng nhập hoặc mật khẩu, hoặc tài khoản đang tạm khóa' });
      }
      return json(200, {
        token: 'tok-' + body.username,
        username: body.username,
        role: entry.role,
        mustChangePassword: entry.mustChange,
      });
    }

    if (method === 'POST' && path === '/auth/password') {
      return json(200, undefined);
    }

    if (method === 'GET' && path === '/desk/stations') {
      return json(200, [{ id: 1, name: 'Quầy 1' }]);
    }

    if (method === 'GET' && path === '/admin/dashboard') {
      return json(200, {
        patients: state.patients.length,
        activeCards: state.patients.filter((p) => p.cardStatus === 'ACTIVE').length,
        lockedCards: state.patients.filter((p) => p.cardStatus === 'LOCKED').length,
        unpaidInvoices: state.invoices.filter((i) => i.status !== 'PAID').length,
        pendingCards: state.pendingCards.length,
        activeStaff: state.accounts.length,
      });
    }

    if (method === 'GET' && path === '/admin/failed-commands') {
      return json(200, []);
    }

    if (method === 'GET' && path.startsWith('/admin/cards/') && path.endsWith('/history')) {
      return json(200, [
        { code: 'HC26000001', status: 'ACTIVE', movedBy: null, createdAt: '22/12/2026 08:30' },
      ]);
    }

    if (method === 'POST' && path.startsWith('/desk/cards/') && path.endsWith('/lock')) {
      state.patients[0].cardStatus = 'LOCKED';
      return json(200, undefined);
    }

    if (method === 'GET' && path === '/admin/pending-cards') {
      return json(200, state.pendingCards);
    }

    if (method === 'GET' && path === '/admin/accounts') {
      return json(200, state.accounts);
    }

    if (method === 'POST' && path === '/admin/accounts') {
      state.accounts.push({ username: body.username, fullName: body.fullName, role: body.role, active: true });
      return json(200, { tempPassword: 'TempStaff99' });
    }

    if (method === 'GET' && path === '/admin/audit') {
      return json(200, state.audit);
    }

    if (method === 'POST' && path === '/admin/cards/issue') {
      const id = 100 + state.commands.size + 1;
      state.commands.set(id, { id, kind: 'ISSUE', status: 'PENDING', code: null, patientCode: body.patientCode, note: null, polls: 0 });
      return json(200, { commandId: id });
    }

    if (method === 'GET' && path === '/desk/patients') {
      const q = (url.searchParams.get('q') ?? '').toLowerCase();
      const filtered = state.patients.filter(
        (p) => p.code.toLowerCase().includes(q) || p.fullName.toLowerCase().includes(q) || p.phone.includes(q),
      );
      return json(200, filtered);
    }

    if (method === 'GET' && path.startsWith('/desk/patients/')) {
      const code = path.split('/').pop()!;
      const p = state.patients.find((x) => x.code === code);
      if (!p) return json(404, { message: 'Không tìm thấy bệnh nhân' });
      return json(200, p);
    }

    if (method === 'POST' && path === '/staff/patients') {
      const code = 'BN00000099';
      state.patients.unshift({
        ...body,
        code,
        allergies: '',
        chronic: '',
        cardCode: null,
        cardStatus: null,
      });
      return json(200, { code, tempPassword: 'TempPat888' });
    }

    if (method === 'GET' && path === '/staff/visits/recent') {
      return json(200, state.waiting.map((w) => ({
        id: w.id,
        patientCode: w.code,
        fullName: w.fullName,
        birthDate: '1999-08-15',
        reason: w.reason,
        status: 'WAITING',
        time: `${w.time} 22/12/2026`,
      })));
    }

    if (method === 'GET' && path === '/staff/invoices') {
      return json(200, state.invoices.filter((i) => i.status !== 'PAID'));
    }

    if (method === 'GET' && path === '/staff/invoices/search') {
      const tab = url.searchParams.get('tab') ?? 'unpaid';
      const items = state.invoices
        .filter((i) => (tab === 'paid' ? i.status === 'PAID' : i.status !== 'PAID'))
        .map((i) => ({
          ...i,
          paidMethod: i.status === 'PAID' ? 'CARD' : null,
          createdDate: '22/12/2026',
          createdAt: '22/12/2026 09:00',
          paidDate: i.status === 'PAID' ? '22/12/2026' : null,
          paidAt: i.status === 'PAID' ? '22/12/2026 09:30' : null,
        }));
      return json(200, {
        count: items.length,
        totalAmount: items.reduce((s, x) => s + x.total, 0),
        items,
      });
    }

    if (method === 'GET' && path.startsWith('/staff/invoices/')) {
      const code = path.split('/').pop()!;
      const inv = state.invoices.find((i) => i.code === code);
      if (!inv) return json(404, { message: 'Không tìm thấy hóa đơn' });
      return json(200, {
        ...inv,
        birthDate: '1999-08-15',
        phone: '0912345678',
        paidMethod: inv.status === 'PAID' ? 'CARD' : null,
        createdAt: '22/12/2026 09:00',
        paidAt: inv.status === 'PAID' ? '22/12/2026 09:30' : null,
        items: [
          { name: 'Tiền khám', quantity: 1, price: 150 },
          { name: 'Paracetamol 500mg', quantity: 20, price: 1 },
        ],
      });
    }

    if (method === 'POST' && path === '/staff/pay-card') {
      const inv = state.invoices.find((i) => i.code === body.code);
      if (!inv) return json(404, { message: 'Không tìm thấy hóa đơn' });
      const id = 200 + state.commands.size + 1;
      inv.status = 'PROCESSING';
      inv.commandId = id;
      state.commands.set(id, { id, kind: 'PAY', status: 'PENDING', code: inv.code, patientCode: inv.patientCode, note: null, polls: 0 });
      return json(200, { commandId: id });
    }

    if (method === 'GET' && path.startsWith('/desk/commands/')) {
      const id = Number(path.split('/').pop());
      const c = state.commands.get(id);
      if (!c) return json(404, { message: 'Không tìm thấy lệnh' });
      c.polls += 1;
      if (c.polls >= 2) {
        c.status = 'DONE';
        const inv = state.invoices.find((i) => i.code === c.code);
        if (inv) {
          inv.status = 'PAID';
          inv.commandId = null;
        }
      }
      return json(200, c);
    }

    if (method === 'GET' && path === '/doctor/waiting') {
      return json(200, state.waiting);
    }

    if (method === 'GET' && path === '/doctor/medicines') {
      return json(200, state.medicines);
    }

    if (method === 'GET' && path === '/doctor/history') {
      return json(200, [
        {
          id: 1,
          date: '21/12/2026',
          patientCode: 'BN00000001',
          fullName: 'Nguyễn Thị Minh Anh',
          reason: 'Khám tổng quát',
          diagnosis: 'Bình thường',
          invoiceCode: 'HD000001',
          total: 170,
          drugs: [{ name: 'Paracetamol 500mg', quantity: 10, unit: 'viên', dosage: 'Ngày 2 viên' }],
        },
      ]);
    }

    if (method === 'GET' && path.startsWith('/doctor/visits/') && path.endsWith('/draft')) {
      const id = Number(path.split('/')[3]);
      const entry = state.drafts.get(id);
      return json(200, entry ?? { draft: null, savedAt: null });
    }

    if (method === 'PUT' && path.startsWith('/doctor/visits/') && path.endsWith('/draft')) {
      const id = Number(path.split('/')[3]);
      const savedAt = '14:20:00 22/12/2026';
      state.drafts.set(id, { draft: body, savedAt });
      const w = state.waiting.find((x) => x.id === id);
      if (w) {
        w.hasDraft = true;
        w.draftSavedAt = savedAt;
      }
      return json(200, { savedAt });
    }

    if (method === 'GET' && path.startsWith('/doctor/visits/') && path.endsWith('/previous')) {
      return json(200, [
        {
          id: 1,
          date: '21/12/2026',
          doctor: 'BS. Nguyễn Minh',
          reason: 'Khám tổng quát',
          diagnosis: 'Bình thường',
          drugs: [{ name: 'Paracetamol 500mg', quantity: 10, unit: 'viên', dosage: 'Ngày 2 viên' }],
        },
      ]);
    }

    if (method === 'GET' && path.startsWith('/doctor/visits/')) {
      const id = Number(path.split('/')[3]);
      if (id === 11) {
        return json(200, {
          patientCode: 'BN00000002',
          fullName: 'Trần Văn Bình',
          birthDate: '1995-03-20',
          gender: 'NAM',
          bloodType: 'A+',
          allergies: '',
          chronic: '',
          photo: null,
          version: 1,
        });
      }
      const p = state.patients[0];
      return json(200, { ...p, patientCode: p.code, version: 1 });
    }

    if (method === 'POST' && path.endsWith('/finish')) {
      const id = Number(path.split('/')[3]);
      if (id === 10 && (!body.allergies || !body.allergies.includes('Penicillin'))) {
        return json(400, { message: 'Mất dữ liệu dị ứng cũ!' });
      }
      state.waiting = state.waiting.filter((w) => w.id !== id);
      state.drafts.delete(id);
      state.invoiceSeq += 1;
      return json(200, { invoiceCode: `HD0000${state.invoiceSeq}` });
    }

    if (method === 'GET' && path === '/me/profile') {
      const p = state.patients[0];
      return json(200, { ...p, patientCode: p.code, version: 1 });
    }

    if (method === 'GET' && path === '/me/visits') {
      return json(200, [
        {
          id: 1,
          date: '21/12/2026',
          reason: 'Khám tổng quát',
          diagnosis: 'Bình thường',
          doctor: 'BS. Nguyễn Minh',
          invoiceCode: 'HD000001',
          total: 170,
          invoiceStatus: 'UNPAID',
          drugs: [{ name: 'Paracetamol 500mg', quantity: 10, unit: 'viên', dosage: 'Ngày 2 viên' }],
        },
      ]);
    }

    if (method === 'GET' && path === '/me/wallet') {
      const p = state.patients[0];
      return json(200, {
        cardCode: p.cardCode,
        cardStatus: p.cardStatus,
        balance: 500,
        transactions: [{ code: 'NT000001', type: 'TOPUP', amount: 500, balance: 500, time: '21/12/2026 08:30' }],
      });
    }

    if (method === 'GET' && path === '/me/requests') {
      return json(200, state.pinRequests);
    }

    if (method === 'POST' && path.endsWith('/pin')) {
      const bytes = Buffer.from(body.cipher, 'base64');
      state.lastPinCipherLen = bytes.length;
      state.pinRequests = [];
      return json(200, undefined);
    }

    if (method === 'POST' && path.endsWith('/reject')) {
      state.rejectedRequestId = Number(path.split('/')[3]);
      state.pinRequests = [];
      return json(200, undefined);
    }

    if (method === 'POST' && path === '/me/card/lock') {
      state.patients[0].cardStatus = 'LOCKED';
      return json(200, undefined);
    }

    return json(404, { message: 'Không tìm thấy API ' + path });
  });
}

async function loginAs(page: Page, username: string, password = 'Pass12345') {
  await page.goto('/login');
  await page.locator('input[name="username"]').fill(username);
  await page.locator('input[name="password"]').fill(password);
  await page.getByRole('button', { name: 'Đăng nhập' }).click();
}

test('T01 & T02: đăng nhập sai báo lỗi tiếng Việt, đăng nhập lần đầu ép đổi mật khẩu', async ({ page }) => {
  await installApiMock(page, createMockState());
  await loginAs(page, 'admin', 'SaiMatKhau');
  await expect(page.getByRole('alert')).toContainText('Sai tên đăng nhập hoặc mật khẩu');

  await loginAs(page, 'bs.moi', 'Pass12345');
  await expect(page).toHaveURL(/\/password$/);
  await expect(page.getByText('Đây là lần đăng nhập đầu')).toBeVisible();
});

test('Luồng 1 (Admin 4 trang): Tổng quan -> Quản lý thẻ -> Chi tiết thẻ -> Xem lịch sử -> Tài khoản', async ({ page }) => {
  await installApiMock(page, createMockState());
  await loginAs(page, 'admin');
  await expect(page).toHaveURL(/\/admin$/);
  await expect(page.getByText('Hồ sơ chờ cấp thẻ lần đầu →')).toBeVisible();
  await expect(page.getByText('Tổng bệnh nhân')).toBeVisible();

  const goAdmin = async (path: string, label: string) => {
    const mobileNav = page.locator('select[aria-label="Nghiệp vụ"]');
    if (await mobileNav.isVisible()) {
      await mobileNav.selectOption(path);
    } else {
      await page.getByRole('link', { name: label }).click();
    }
  };

  // Sang Quản lý thẻ -> tab Thẻ đã cấp -> Xem chi tiết -> Xem lịch sử (lọc sẵn HC26000001)
  await goAdmin('/cards', 'Quản lý thẻ');
  await expect(page).toHaveURL(/\/cards$/);
  await page.getByRole('tab', { name: /Thẻ đã cấp/ }).click();
  await page.getByRole('button', { name: 'Xem chi tiết' }).first().click();
  await expect(page.getByText('Lịch sử các thẻ của bệnh nhân')).toBeVisible();
  await page.getByRole('button', { name: 'Xem lịch sử' }).click();
  await expect(page).toHaveURL(/\/audit\?target=HC26000001/);

  // Sang Tài khoản nhân sự -> tạo tài khoản hiện mật khẩu tạm + nút sao chép
  await goAdmin('/accounts', 'Tài khoản nhân sự');
  await expect(page).toHaveURL(/\/accounts$/);
  await page.getByRole('button', { name: '+ Tạo tài khoản' }).click();
  await page.locator('input[name="username"]').fill('nv.hoa');
  await page.locator('input[name="fullName"]').fill('Nguyễn Thị Hoa');
  await page.getByRole('button', { name: 'Tạo tài khoản', exact: true }).click();

  await expect(page.getByRole('status')).toContainText('TempStaff99');
  await expect(page.getByRole('button', { name: 'Sao chép mật khẩu tạm' })).toBeVisible();
});

test('Luồng 2 & 4 (Nhân viên 4 trang): tiếp nhận, thu ngân, ví & thẻ, hồ sơ bệnh nhân', async ({ page }) => {
  await installApiMock(page, createMockState());
  await loginAs(page, 'staff1');
  await expect(page).toHaveURL(/\/reception$/);
  await expect(page.getByRole('heading', { name: 'Tiếp nhận khám' })).toBeVisible();

  const goStaff = async (path: string, label: string) => {
    const mobileNav = page.locator('select[aria-label="Nghiệp vụ"]');
    if (await mobileNav.isVisible()) {
      await mobileNav.selectOption(path);
    } else {
      await page.getByRole('link', { name: label }).click();
    }
  };

  // Sang Thu ngân -> mở hóa đơn PROCESSING (khóa tiền mặt) -> mở HD000001 thu bằng thẻ
  await goStaff('/cashier', 'Thu ngân');
  await expect(page).toHaveURL(/\/cashier$/);
  await expect(page.getByText('Số hóa đơn khớp bộ lọc:')).toBeVisible();

  await page.locator('text=HD000002 >> visible=true').click();
  await expect(page.getByText(/Đang chờ xác nhận từ thẻ/)).toBeVisible();
  await page.getByRole('button', { name: '← Quay lại danh sách' }).click();

  await page.locator('text=HD000001 >> visible=true').click();
  await page.getByRole('button', { name: 'Thu bằng thẻ' }).click();
  await expect(page.getByText(/Đã hoàn tất/)).toBeVisible({ timeout: 6000 });

  // Sang Ví & thẻ
  await goStaff('/wallet', 'Ví & thẻ');
  await expect(page).toHaveURL(/\/wallet$/);
  await expect(page.getByRole('heading', { name: 'Ví & thẻ' })).toBeVisible();

  // Sang Hồ sơ bệnh nhân -> tạo mới
  await goStaff('/patients', 'Hồ sơ bệnh nhân');
  await expect(page).toHaveURL(/\/patients$/);
  await page.getByRole('button', { name: '+ Tạo hồ sơ' }).click();
  await page.locator('form input').nth(0).fill('Lê Văn Cường');
  await page.locator('form input[type="date"]').fill('1992-05-10');
  await page.locator('form input').nth(2).fill('Hà Nội');
  await page.locator('form input[inputmode="tel"]').fill('0987654321');
  await page.getByRole('button', { name: 'Tạo hồ sơ', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('BN00000099');
  await expect(page.getByRole('status')).toContainText('TempPat888');
});

test('Luồng 3 (Bác sĩ 3 trang): nghiệm thu lượt A/B tách biệt, lưu nháp, xem lịch sử quay lại, không kê thuốc & có thuốc', async ({ page }) => {
  await installApiMock(page, createMockState());
  await loginAs(page, 'bs.minh');
  await expect(page).toHaveURL(/\/doctor\/waiting$/);

  // Mở lượt A (BN00000001)
  await page.locator('button:has-text("Mở lượt khám") >> visible=true').first().click();
  await expect(page).toHaveURL(/\/doctor\/exam\?visit=10$/);
  await expect(page.getByText('Penicillin')).toBeVisible();

  // Nhập chẩn đoán -> Lưu nháp -> tải lại trang -> giữ nguyên chẩn đoán
  await page.locator('textarea[placeholder*="triệu chứng"]').fill('Viêm họng cấp');
  await page.getByRole('button', { name: 'Lưu nháp' }).first().click();
  await expect(page.getByText(/Đã lưu lúc 14:20:00/)).toBeVisible();
  await page.reload();
  await expect(page.locator('textarea[placeholder*="triệu chứng"]')).toHaveValue('Viêm họng cấp');

  // Về hàng chờ -> mở lượt B (BN00000002) -> kiểm tra tách biệt dữ liệu -> hoàn tất không kê thuốc
  await page.getByRole('button', { name: '← Về hàng chờ' }).click();
  await expect(page).toHaveURL(/\/doctor\/waiting$/);
  await page.locator('button:has-text("Mở lượt khám") >> visible=true').first().click();
  await expect(page).toHaveURL(/\/doctor\/exam\?visit=11$/);
  await expect(page.locator('textarea[placeholder*="triệu chứng"]')).toHaveValue('');
  await page.locator('textarea[placeholder*="triệu chứng"]').fill('Khám sức khỏe định kỳ');
  await page.getByRole('button', { name: 'Hoàn tất khám & tạo hóa đơn' }).click();
  await expect(page.getByRole('heading', { name: 'Đã lập hóa đơn HD000098' })).toBeVisible();
  await page.getByRole('button', { name: 'Về hàng chờ' }).click();

  // Quay lại lượt A -> xem lịch sử lọc sẵn BN00000001 -> bấm Trở lại lượt đang khám -> giữ nguyên bản nháp
  await page.getByRole('button', { name: /Tiếp tục khám – Nguyễn Thị Minh Anh/ }).click();
  await page.getByRole('button', { name: 'Xem lần khám trước' }).click();
  await expect(page).toHaveURL(/\/doctor\/history\?patient=BN00000001&fromVisit=10/);
  await page.getByRole('button', { name: '← Trở lại lượt đang khám' }).click();
  await expect(page.locator('textarea[placeholder*="triệu chứng"]')).toHaveValue('Viêm họng cấp');

  // Sang đơn thuốc -> thêm dòng bắt đầu ở "Chọn thuốc…" -> đổi thuốc xóa lý do vượt cảnh báo -> hoàn tất tạo đúng 1 hóa đơn
  await page.getByRole('button', { name: 'Sang đơn thuốc →' }).click();
  await page.getByRole('button', { name: '+ Thêm thuốc' }).click();
  const medSelect = page.locator('.drug-row select');
  await expect(medSelect).toHaveValue('');

  await medSelect.selectOption('2');
  await expect(page.getByText(/Cảnh báo dị ứng/)).toBeVisible();
  await page.locator('.error input').fill('Lý do cũ cần bị xóa');
  await medSelect.selectOption('1');
  await medSelect.selectOption('2');
  await expect(page.locator('.error input')).toHaveValue('');

  await page.locator('.drug-row input[placeholder*="Sáng 1 viên"]').fill('Ngày 2 viên');
  await page.locator('.error input').fill('Bệnh nhân đã test lại không phản ứng');
  await page.getByRole('button', { name: 'Hoàn tất khám & tạo hóa đơn' }).click();

  await expect(page.getByRole('heading', { name: 'Đã lập hóa đơn HD000099' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Về hàng chờ' })).toBeVisible();
});

test('Luồng 5 (Bệnh nhân): mã hóa PIN RSA-OAEP 256 byte trên web và khóa thẻ báo mất', async ({ page }) => {
  const state = createMockState();
  await installApiMock(page, state);
  await loginAs(page, 'BN00000001');
  await expect(page).toHaveURL(/\/me$/);

  await expect(page.getByText(/Yêu cầu xác nhận PIN tại Quầy 1/)).toBeVisible();
  await page.locator('.pin-request input').fill('839201');
  await page.getByRole('button', { name: 'Xác nhận giao dịch' }).click();
  await expect(page.getByText(/Đã gửi bản mã PIN \(256 byte\)/)).toBeVisible();
  expect(state.lastPinCipherLen).toBe(256);

  page.once('dialog', (d) => d.accept());
  await page.getByRole('button', { name: 'Báo mất, khóa thẻ' }).click();
  await expect(page.getByText('Đang bị khóa')).toBeVisible();
});

test('Luồng 6 (T03 & T18): chặn điều hướng trái phép giữa 4 vai trò và báo lỗi mất kết nối', async ({ page }) => {
  await installApiMock(page, createMockState());
  await loginAs(page, 'bs.minh');
  await expect(page).toHaveURL(/\/doctor\/waiting$/);

  await page.goto('/cards');
  await expect(page).toHaveURL(/\/doctor\/waiting$/);
  await page.goto('/desk');
  await expect(page).toHaveURL(/\/doctor\/waiting$/);

  // T18: tắt backend không trắng trang
  await page.route('**/api/auth/login', (r) => r.abort('connectionrefused'));
  await page.evaluate(() => sessionStorage.clear());
  await loginAs(page, 'admin', 'Pass12345');
  await expect(page.getByRole('alert')).toContainText('Không kết nối được máy chủ');
});
