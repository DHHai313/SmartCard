const MAX_BYTES = 6144;

/** Cắt vuông, thu nhỏ và nén JPEG tới khi vừa 6 KB. Trả Base64 thuần (không có prefix data:). */
export async function toCardPhoto(file: File): Promise<string> {
  const img = await createImageBitmap(file);
  try {
    const side = Math.min(img.width, img.height);
    for (const size of [160, 128, 112, 96, 80]) {
      const canvas = document.createElement('canvas');
      canvas.width = canvas.height = size;
      const ctx = canvas.getContext('2d');
      if (!ctx) throw new Error('Trình duyệt không hỗ trợ xử lý ảnh');
      ctx.drawImage(
        img,
        (img.width - side) / 2,
        (img.height - side) / 2,
        side,
        side,
        0,
        0,
        size,
        size,
      );
      for (const quality of [0.85, 0.7, 0.55, 0.4]) {
        const base64 = canvas.toDataURL('image/jpeg', quality).split(',')[1];
        if (base64 && atob(base64).length <= MAX_BYTES) return base64;
      }
    }
    throw new Error('Không nén được ảnh xuống dưới 6 KB, hãy chọn ảnh khác');
  } finally {
    img.close();
  }
}

export const photoUrl = (base64: string | null | undefined) =>
  base64 ? 'data:image/jpeg;base64,' + base64 : undefined;
