import { useSyncExternalStore } from 'react'

// Điều hướng bằng hash (#/dang-nhap): không cần thư viện, và server không phải trả index.html cho mọi đường dẫn.
const subscribe = (onChange: () => void) => {
  addEventListener('hashchange', onChange)
  return () => removeEventListener('hashchange', onChange)
}

export function useRoute(): string {
  return useSyncExternalStore(subscribe, () => location.hash.slice(1) || '/')
}

export function navigate(path: string) {
  location.hash = '#' + path
}

const RETURN_KEY = 'plandi.returnTo'

/** Nhớ chỗ cần quay lại sau đăng ký/đăng nhập (ví dụ link mời mở khi chưa đăng nhập). Cùng tab nên dùng sessionStorage. */
export function rememberReturn(path: string) {
  try {
    sessionStorage.setItem(RETURN_KEY, path)
  } catch {
    // Trình duyệt chặn lưu trữ: đăng nhập xong về trang chủ.
  }
}

export function takeReturn(): string | null {
  try {
    const path = sessionStorage.getItem(RETURN_KEY)
    sessionStorage.removeItem(RETURN_KEY)
    return path
  } catch {
    return null
  }
}
