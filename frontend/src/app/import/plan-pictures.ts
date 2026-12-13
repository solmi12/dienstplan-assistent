/** Photos and PDF of a plan: which files they are, and photos made smaller before the upload. */

/** Photos (JPG, PNG, WebP, GIF) and PDF the backend's AI reads; by name, else by the browser's type. */
export function isPlanPicture(file: File): boolean {
  return (
    /\.(pdf|jpe?g|png|webp|gif)$/i.test(file.name) ||
    ['application/pdf', 'image/jpeg', 'image/png', 'image/webp', 'image/gif'].includes(file.type)
  );
}

/** Longest side of a photo after shrinking: sharp enough for a plan table, small enough to upload several. */
export const PHOTO_MAX_SIDE = 2400;

/**
 * A phone photo is often 4-8 MB: shrunk to at most PHOTO_MAX_SIDE pixels as JPEG (usually under 1 MB), so several
 * fit into one upload (10 MB). PDF, GIF and small photos stay as they are; if the browser cannot draw it, too.
 */
export async function shrinkPhoto(file: File): Promise<File> {
  const photo =
    /^image\/(jpeg|png|webp)$/.test(file.type) || /\.(jpe?g|png|webp)$/i.test(file.name);
  if (!photo || typeof createImageBitmap !== 'function' || typeof document === 'undefined')
    return file;
  try {
    const bitmap = await createImageBitmap(file);
    const scale = Math.min(1, PHOTO_MAX_SIDE / Math.max(bitmap.width, bitmap.height));
    if (scale === 1 && file.size < 1_500_000) return file;
    const canvas = document.createElement('canvas');
    canvas.width = Math.round(bitmap.width * scale);
    canvas.height = Math.round(bitmap.height * scale);
    canvas.getContext('2d')?.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
    const blob = await new Promise<Blob | null>((done) => canvas.toBlob(done, 'image/jpeg', 0.85));
    if (!blob) return file;
    const name = file.name.replace(/\.[^.]*$/, '') + '.jpg';
    return new File([blob], name, { type: 'image/jpeg' });
  } catch {
    return file;
  }
}
