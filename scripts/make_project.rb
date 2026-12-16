#!/usr/bin/env ruby
# Generates Pulse.xcodeproj from the sources (requires the xcodeproj gem).
require 'xcodeproj'
require 'fileutils'

root = File.expand_path('..', __dir__)
project_path = File.join(root, 'Pulse.xcodeproj')
FileUtils.rm_rf(project_path)

project = Xcodeproj::Project.new(project_path)
project.root_object.attributes['LastUpgradeCheck'] = '1600'

app = project.new_target(:application, 'Pulse', :ios, '18.0')
app.product_reference.name = 'Pulse.app'

source_root = File.join(root, 'Pulse')

add_dir = lambda do |group, dir|
  Dir.children(dir).sort.each do |entry|
    next if entry.end_with?('.lproj')
    path = File.join(dir, entry)
    if entry.end_with?('.xcassets')
      ref = group.new_reference(entry)
      app.resources_build_phase.add_file_reference(ref)
    elsif File.directory?(path)
      subgroup = group.new_group(entry, entry)
      add_dir.call(subgroup, path)
    elsif entry.end_with?('.swift')
      ref = group.new_reference(entry)
      app.source_build_phase.add_file_reference(ref)
    end
  end
end

app_group = project.main_group.new_group('Pulse', 'Pulse')
add_dir.call(app_group, source_root)

lproj_dirs = Dir.glob(File.join(source_root, '*.lproj')).sort
unless lproj_dirs.empty?
  variant = app_group.new_variant_group('Localizable.strings')
  lproj_dirs.each do |dir|
    language = File.basename(dir, '.lproj')
    ref = variant.new_reference("#{language}.lproj/Localizable.strings")
    ref.name = language
    ref.last_known_file_type = 'text.plist.strings'
  end
  app.resources_build_phase.add_file_reference(variant)
end

project.root_object.development_region = 'en'
project.root_object.known_regions = %w[en ru fa es pt zh-Hans pl uk hi]

app_settings = {
  'PRODUCT_BUNDLE_IDENTIFIER' => 'com.ludens.pulse',
  'PRODUCT_NAME' => '$(TARGET_NAME)',
  'GENERATE_INFOPLIST_FILE' => 'NO',
  'INFOPLIST_FILE' => 'Pulse/Info.plist',
  'TARGETED_DEVICE_FAMILY' => '1',
  'SWIFT_VERSION' => '5.0',
  'IPHONEOS_DEPLOYMENT_TARGET' => '18.0',
  'CODE_SIGN_STYLE' => 'Automatic',
  'ASSETCATALOG_COMPILER_APPICON_NAME' => 'AppIcon',
  'ASSETCATALOG_COMPILER_GLOBAL_ACCENT_COLOR_NAME' => 'AccentColor',
  'ENABLE_PREVIEWS' => 'YES',
  'MARKETING_VERSION' => '1.13',
  'CURRENT_PROJECT_VERSION' => '14',
  'SWIFT_EMIT_LOC_STRINGS' => 'YES',
  'LD_RUNPATH_SEARCH_PATHS' => '$(inherited) @executable_path/Frameworks'
}

app.build_configurations.each do |config|
  app_settings.each { |key, value| config.build_settings[key] = value }
end

# UI test bundle
ui_tests = project.new_target(:ui_test_bundle, 'PulseUITests', :ios, '18.0')
ui_group = project.main_group.new_group('PulseUITests', 'PulseUITests')
Dir.glob(File.join(root, 'PulseUITests', '*.swift')).sort.each do |path|
  ref = ui_group.new_reference(File.basename(path))
  ui_tests.source_build_phase.add_file_reference(ref)
end
ui_tests.add_dependency(app)

ui_settings = {
  'PRODUCT_BUNDLE_IDENTIFIER' => 'com.ludens.pulse.uitests',
  'PRODUCT_NAME' => '$(TARGET_NAME)',
  'GENERATE_INFOPLIST_FILE' => 'YES',
  'SWIFT_VERSION' => '5.0',
  'IPHONEOS_DEPLOYMENT_TARGET' => '18.0',
  'TARGETED_DEVICE_FAMILY' => '1',
  'TEST_TARGET_NAME' => 'Pulse',
  'CODE_SIGN_STYLE' => 'Automatic',
  'LD_RUNPATH_SEARCH_PATHS' => '$(inherited) @executable_path/Frameworks @loader_path/Frameworks'
}

ui_tests.build_configurations.each do |config|
  ui_settings.each { |key, value| config.build_settings[key] = value }
end

# Unit test bundle
unit_tests = project.new_target(:unit_test_bundle, 'PulseTests', :ios, '18.0')
unit_group = project.main_group.new_group('PulseTests', 'PulseTests')
Dir.glob(File.join(root, 'PulseTests', '*.swift')).sort.each do |path|
  ref = unit_group.new_reference(File.basename(path))
  unit_tests.source_build_phase.add_file_reference(ref)
end
unit_tests.add_dependency(app)

unit_settings = {
  'PRODUCT_BUNDLE_IDENTIFIER' => 'com.ludens.pulse.tests',
  'PRODUCT_NAME' => '$(TARGET_NAME)',
  'GENERATE_INFOPLIST_FILE' => 'YES',
  'SWIFT_VERSION' => '5.0',
  'IPHONEOS_DEPLOYMENT_TARGET' => '18.0',
  'TARGETED_DEVICE_FAMILY' => '1',
  'TEST_HOST' => '$(BUILT_PRODUCTS_DIR)/Pulse.app/$(BUNDLE_EXECUTABLE_FOLDER_PATH)/Pulse',
  'BUNDLE_LOADER' => '$(TEST_HOST)',
  'CODE_SIGN_STYLE' => 'Automatic',
  'LD_RUNPATH_SEARCH_PATHS' => '$(inherited) @executable_path/Frameworks @loader_path/Frameworks'
}

unit_tests.build_configurations.each do |config|
  unit_settings.each { |key, value| config.build_settings[key] = value }
end

project.build_configurations.each do |config|
  config.build_settings['IPHONEOS_DEPLOYMENT_TARGET'] = '18.0'
  config.build_settings['SWIFT_VERSION'] = '5.0'
  config.build_settings['SDKROOT'] = 'iphoneos'
  config.build_settings['ALWAYS_SEARCH_USER_PATHS'] = 'NO'
end

project.save

# Shared scheme with the UI test target in the Test action
scheme = Xcodeproj::XCScheme.new
scheme.add_build_target(app)
scheme.add_test_target(unit_tests)
scheme.add_test_target(ui_tests)
scheme.set_launch_target(app)
scheme.save_as(project_path, 'Pulse', true)

check = Xcodeproj::Project.open(project_path)
target = check.targets.find { |t| t.name == 'Pulse' }
tests = check.targets.find { |t| t.name == 'PulseUITests' }
unit = check.targets.find { |t| t.name == 'PulseTests' }
raise 'no targets' if target.nil? || tests.nil? || unit.nil?
puts "OK: #{target.name} swift=#{target.source_build_phase.files.count} res=#{target.resources_build_phase.files.count} | " \
     "#{tests.name} swift=#{tests.source_build_phase.files.count} | ios=#{target.deployment_target}"
