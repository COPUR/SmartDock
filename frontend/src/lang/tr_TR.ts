import workspace from './modules/workspace.tr_TR';
import wallet from './modules/wallet.tr_TR';
import sandbox from './modules/sandbox.tr_TR';
import market from './modules/market.tr_TR';
import monitor from './modules/monitor.tr_TR';
import profile from './modules/profile.tr_TR';
import { shellTrTR } from '@/lang/modules/shell.tr_TR';
import { authTrTR } from '@/lang/modules/auth.tr_TR';
import { layoutTrTR } from '@/lang/modules/layout.tr_TR';
import { systemTrTR } from '@/lang/modules/system.tr_TR';

export default {
  route: {
    dashboard: 'Ana Sayfa',
    document: 'Dokümantasyon'
  },
  login: {
    welcome: 'Tekrar Hoş Geldiniz',
    tenant: 'Kiracı',
    tenantPlaceholder: 'Kiracı seçin',
    account: 'Hesap',
    phoneOrAccount: 'Telefon / Hesap',
    phoneOrAccountPlaceholder: 'Telefon numarası veya hesap',
    accountNotFound:
      'Bu hesap için erişilebilir bir kiracı bulunamadı (hesap mevcut değil veya kiracı devre dışı/süresi dolmuş). Yöneticinizle iletişime geçin',
    specifyTenant: 'Belirli bir kiracı ile giriş yap',
    specifyTenantPlaceholder: 'Giriş yapılacak kiracıyı seçin',
    pickTenantTitle: 'Kiracınızı seçin',
    pickTenantHint: 'Bu telefon/hesap birden fazla kiracıya ait. Devam etmek için birini seçin',
    otherWays: 'Diğer giriş seçenekleri',
    refreshCode: 'Doğrulama kodunu yenile',
    showPassword: 'Şifreyi göster',
    hidePassword: 'Şifreyi gizle',
    selectPlaceholder: 'Lütfen bir şirket adı seçin veya girin',
    username: 'Kullanıcı Adı',
    password: 'Şifre',
    login: 'Giriş Yap',
    logging: 'Giriş yapılıyor...',
    code: 'Doğrulama Kodu',
    rememberPassword: 'Beni hatırla',
    switchRegisterPage: 'Şimdi kayıt ol',
    forgotPassword: 'Şifrenizi mi unuttunuz?',
    forgotTitle: 'Şifre Sıfırla',
    forgotStep1:
      'Telefon numaranızı veya hesabınızı girin; doğrulama kodu bu hesaba bağlı e-posta adresine gönderilecektir (önce profilinizden bir e-posta bağlayın)',
    forgotLoginId: 'Telefon / Hesap',
    forgotSendCode: 'Kod Gönder',
    forgotPickTenant: 'Bu hesap birden fazla kuruluşa ait. Sıfırlamak istediğiniz kuruluşu seçin',
    forgotCodeSent: 'Doğrulama kodu {email} adresine gönderildi',
    forgotEmailCode: 'E-posta Doğrulama Kodu',
    forgotNewPassword: 'Yeni Şifre',
    forgotConfirmPassword: 'Yeni Şifreyi Onayla',
    demoEnter: 'Demoya gir →',
    demoLogging: 'Demoya giriliyor…',
    demoTag: 'Demo',
    demoHint: 'Kayıt gerekmez',
    forgotSubmit: 'Şifreyi Sıfırla',
    forgotSuccess: 'Şifre başarıyla sıfırlandı, lütfen yeni şifrenizle giriş yapın',
    agreementPrefix: 'Okudum ve kabul ediyorum: ',
    userAgreement: 'Kullanıcı Sözleşmesi',
    agreementConj: ' ve ',
    privacyPolicy: 'Gizlilik Politikası',
    agreementUncheckTip: 'Lütfen önce Kullanıcı Sözleşmesi ve Gizlilik Politikasını okuyup kabul edin',
    legalLinks: 'Yasal Belgeler',
    rule: {
      tenantId: {
        required: 'Lütfen kiracı kimliğinizi girin'
      },
      username: {
        required: 'Lütfen telefon numaranızı veya hesabınızı girin'
      },
      password: {
        required: 'Lütfen şifrenizi girin',
        length: 'Şifre uzunluğu {min} ile {max} karakter arasında olmalıdır',
        pattern: 'Geçersiz karakterler içeremez: {strings}'
      },
      confirmPassword: {
        required: 'Lütfen şifrenizi tekrar girin',
        equalToPassword: 'İki şifre birbiriyle eşleşmiyor'
      },
      code: {
        required: 'Lütfen doğrulama kodunu girin'
      }
    },
    social: {
      wechat: 'WeChat ile Giriş',
      maxkey: 'MaxKey ile Giriş',
      topiam: 'TopIam ile Giriş',
      gitee: 'Gitee ile Giriş',
      github: 'GitHub ile Giriş'
    }
  },
  register: {
    selectPlaceholder: 'Lütfen bir şirket adı seçin veya girin',
    username: 'Kullanıcı Adı',
    password: 'Şifre',
    confirmPassword: 'Şifreyi Onayla',
    register: 'Kayıt Ol',
    registering: 'Kayıt olunuyor...',
    registerSuccess: 'Tebrikler, {username} hesabınız başarıyla oluşturuldu!',
    code: 'Doğrulama Kodu',
    switchLoginPage: 'Mevcut hesapla giriş yap',
    inviteOnly: 'Kayıt yalnızca davetiye ile yapılır',
    inviteOnlyTip: 'Lütfen kuruluş yöneticinizden bir davet bağlantısı isteyin ve kayıt olmak için tarayıcıda açın.',
    inviteInvalidTip: 'Davet bağlantısı geçersiz veya süresi dolmuş. Lütfen yöneticinizden yeni davet isteyin.',
    joining: 'Katılmaya davet edildiniz',
    inviteRole: 'Kayıt sonrası rol',
    inviteExpire: 'Davet geçerlilik tarihi',
    phonenumber: 'Telefon Numarası (Giriş Hesabı)',
    nickName: 'Ad Soyad',
    email: 'E-posta (İsteğe bağlı)',
    rule: {
      tenantId: {
        required: 'Lütfen kiracı kimliğinizi girin'
      },
      username: {
        required: 'Lütfen hesabınızı girin',
        length: 'Kullanıcı hesabı {min} ile {max} karakter arasında olmalıdır'
      },
      phonenumber: {
        required: 'Lütfen telefon numaranızı girin',
        pattern: 'Lütfen geçerli bir 11 haneli telefon numarası girin'
      },
      nickName: {
        required: 'Lütfen adınızı ve soyadınızı girin',
        length: 'Ad soyad 30 karakteri geçemez'
      },
      email: {
        pattern: 'Lütfen geçerli bir e-posta adresi girin'
      },
      password: {
        required: 'Lütfen şifrenizi girin',
        length: 'Kullanıcı şifresi {min} ile {max} karakter arasında olmalıdır',
        pattern: 'Geçersiz karakterler içeremez: {strings}'
      },
      code: {
        required: 'Lütfen doğrulama kodunu girin'
      },
      confirmPassword: {
        required: 'Lütfen şifrenizi tekrar girin',
        equalToPassword: 'İki şifre birbiriyle eşleşmiyor'
      }
    }
  },
  navbar: {
    search: 'Sayfalarda ara',
    full: 'Tam Ekran',
    exitFull: 'Tam Ekrandan Çık',
    language: 'Dil',
    dashboard: 'Ana Sayfa',
    document: 'Dokümantasyon',
    message: 'Mesajlar',
    layoutSize: 'Düzen Boyutu',
    selectTenant: 'Kiracı Seç',
    layoutSetting: 'Düzen Ayarları',
    personalCenter: 'Kişisel Merkez',
    logout: 'Çıkış Yap'
  },
  shell: shellTrTR,
  auth: authTrTR,
  layout: layoutTrTR,
  system: systemTrTR,
  workspace,
  wallet,
  sandbox,
  market,
  monitor,
  profile,
};
