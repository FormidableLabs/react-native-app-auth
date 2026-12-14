require 'json'

package = JSON.parse(File.read(File.join(__dir__, 'package.json')))

Pod::Spec.new do |s|
  s.name         = package['name']
  s.version      = package['version']
  s.summary      = package['description']
  s.license      = package['license']
  s.authors      = package['author']
  s.homepage     = package['homepage']
  s.platform     = :ios, '15.1'
  s.source       = { :git => 'https://github.com/FormidableLabs/react-native-app-auth.git', :tag => "v#{s.version}" }
  s.source_files  = 'ios/**/*.{h,m,mm,swift}'
  # Swift Package Manager only: the manifest, and the bridge RNAppAuth.mm uses when SwiftPM builds the
  # Swift core as a module of its own.
  s.exclude_files = 'ios/Package.swift', 'ios/SwiftPM/**/*'
  # Apps import RNAppAuth.h and the two flow manager headers; the presenter lookup and the redirect
  # router are internal. The Expo adapter pod declares the router's C functions itself.
  s.private_header_files = 'ios/RNAppAuthPresentation.h', 'ios/RNAppAuthRedirects.h'
  s.requires_arc = true
  s.swift_version = '5.9'
  s.dependency 'AppAuth', '~> 3.0'

  # React Native's helper adds React-Core, the generated RNAppAuthSpec code (ReactCodegen) and the
  # TurboModule headers and C++ flags the .mm needs.
  install_modules_dependencies(s)
end
